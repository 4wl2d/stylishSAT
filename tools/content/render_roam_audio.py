#!/usr/bin/env python3
# /// script
# requires-python = ">=3.12"
# dependencies = ["piper-tts==1.8.0", "onnxruntime==1.32.0", "numpy==2.5.5"]
# ///
"""Author Free Roam v1 voice notes. Requires ffmpeg (libopus) and ffprobe.

    python3 tools/content/render_roam_audio.py --check
    uv run --script tools/content/render_roam_audio.py --render --download

Checking is offline and uses only the standard library and FFmpeg. Rendering
reuses the Listening voice pins. Omit --download to require cached voices.
The renderer is for authoring only. Never replace a published audio version.
"""
import argparse
import array
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/main/assets"
SCENES = ASSETS / "roam/v1"
AUDIO = ASSETS / "audio/roam/v1"
PINS = json.loads((ROOT / "docs/content/listening-voices-manifest.json").read_bytes())
THEMES = ("harbour", "market", "streets", "studio", "radio", "square")

# The source manifest pins each ONNX file. Pin its companion configuration too.
CONFIG_SHA256 = {
    "GB_F": "9e7fb5b5671612c22f3c81cbe46c1ae87b031a4632bcb509e499dad6f1e2adec",
    "US_F1": "5681426d4aead22195de70531eeeeddb46493cfaffc5764b2ea3db73428b651c",
    "US_F2": "7e1f4634af596d83cca997fb7a931ba80b70f8a316a2655ee69c55365e0ace14",
    "US_M1": "af60f177b6b550f3d7a302720c0fb89e7f94a82b5dca464775ef63b1c69ba09a",
    "US_M2": "6c2db7f558a4a8deb9fe822583c1c5105f6c4e834dd0f9de8ad17a888ee9fe1d",
}

# Longer phonemes for the faster readers keep short notes easy to follow.
LENGTH_SCALE = {"GB_F": 1.24, "US_F1": 1.35, "US_F2": 1.33, "US_M1": 1.08, "US_M2": 1.35}
# Slow the notes where a deadline, name or order detail is easy to miss.
NOTE_LENGTH_SCALE = {
    "studio-map-link": 1.13,
    "studio-shop-update": 1.13,
    "studio-priorities": 1.13,
    "studio-courier": 1.40,
    "radio-for-nell": 1.40,
}

# Assign by scene ID so reordering a lesson never changes its speaker.
CAST = {
    "harbour-say-hello": "US_M1",
    "harbour-book-delivery": "US_F2",
    "harbour-book-swap": "US_F1",
    "harbour-evening-walk": "GB_F",
    "harbour-lantern-crew": "US_M1",
    "harbour-group-photo": "US_F1",
    "market-breakfast": "US_F1",
    "market-picnic-bread": "US_M1",
    "market-berry-prices": "US_M2",
    "market-pie-filling": "US_F2",
    "market-side-swap": "US_F2",
    "market-order-mixup": "US_F1",
    "streets-lantern-stall": "US_F2",
    "streets-paper-workshop": "US_M1",
    "streets-meeting-gate": "US_F2",
    "streets-river-bus": "US_F2",
    "streets-missing-bag": "US_F2",
    "streets-last-ferry": "US_F2",
    "studio-map-link": "US_M1",
    "studio-print-day": "US_F1",
    "studio-shop-update": "US_M1",
    "studio-courier": "US_F2",
    "studio-priorities": "US_M1",
    "studio-poster-review": "GB_F",
    "radio-first-song": "US_M2",
    "radio-ticket-window": "US_F2",
    "radio-ferry-horn": "GB_F",
    "radio-unlikely-duet": "US_M1",
    "radio-folded-score": "US_F1",
    "radio-for-nell": "US_F2",
    "square-bench-map": "US_M1",
    "square-market-poll": "GB_F",
    "square-bread-sales": "US_F1",
    "square-evening-music": "GB_F",
    "square-stage-plan": "GB_F",
    "square-trial-deal": "GB_F",
}


def scripts():
    notes = {}
    for theme in THEMES:
        scenes = json.loads((SCENES / f"{theme}.json").read_bytes())
        if len(scenes) != 6:
            raise ValueError(f"{theme} needs six scenes")
        for scene in scenes:
            name = scene["id"]
            if name in notes or not re.fullmatch(theme + r"(-[a-z0-9]+)+", name):
                raise ValueError(f"Invalid or repeated scene ID {name}")
            texts = [task["text"] for task in scene["tasks"] if task["kind"] == "listen"]
            if len(texts) != 1 or not texts[0].strip():
                raise ValueError(f"Expected one voice note in {name}")
            notes[name] = texts[0]
    if notes.keys() != CAST.keys():
        raise ValueError(f"Update speaker assignments for {notes.keys() ^ CAST.keys()}")
    return notes


def prepare_model(key, directory, download):
    voice = PINS["voices"][key]
    catalog = PINS["engine"]["voiceCatalog"]
    url = f"{catalog['repository']}/resolve/{catalog['revision']}/{voice['modelFile']}"
    model = directory / Path(voice["modelFile"]).name
    for suffix, digest in [("", voice["modelSha256"]), (".json", CONFIG_SHA256[key])]:
        path = model.with_name(model.name + suffix)
        source = path
        if not path.exists():
            if not download:
                raise FileNotFoundError(f"Missing {path}. Use --download to fetch pinned voices.")
            source = path.with_suffix(path.suffix + ".part")
            with urlopen(url + suffix, timeout=90) as response, source.open("wb") as output:
                shutil.copyfileobj(response, output)
        with source.open("rb") as stream:
            actual = hashlib.file_digest(stream, "sha256").hexdigest()
        if actual != digest or (not suffix and source.stat().st_size != voice["modelBytes"]):
            raise ValueError(f"Voice file does not match its pin: {source}")
        if source != path:
            source.replace(path)
    return model


def render(name, text, model, target):
    import numpy as np
    import onnxruntime
    from piper import PiperVoice, SynthesisConfig
    from piper.phonemize_espeak import ESPEAK_DATA_DIR

    # Start a fresh seeded session so editing one note does not change the others.
    onnxruntime.set_seed(41)
    # eSpeak rejects long absolute data paths in nested uv environments.
    data_dir = min(ESPEAK_DATA_DIR, Path(os.path.relpath(ESPEAK_DATA_DIR)), key=lambda p: len(str(p)))
    voice = PiperVoice.load(model, espeak_data_dir=data_dir)
    timing = PINS["engine"]["assembly"]
    rate = voice.config.sample_rate
    config = SynthesisConfig(length_scale=NOTE_LENGTH_SCALE.get(name, LENGTH_SCALE[CAST[name]]))
    # John's default pronunciation runs "sister Mia" together. Supply the
    # two syllables of the name to Piper, retaining the exact source transcript.
    if name == "harbour-say-hello":
        text = text.replace("Mia", "[[mˈiːʌ]]")

    def pause(field):
        return np.zeros(round(rate * timing[field]), dtype=np.float32)

    parts = [pause("leadInSeconds")]
    for index, chunk in enumerate(voice.synthesize(text, config)):
        if index:
            parts.append(pause("pauseBetweenSentencesSeconds"))
        samples = chunk.audio_float_array
        rms = np.sqrt(np.mean(samples ** 2))
        if not np.isfinite(rms) or rms < 1e-5:
            raise ValueError(f"Silent or invalid sentence in {name}")
        gain = min(timing["perTurnRmsTarget"] / rms, timing["peakCeiling"] / np.max(np.abs(samples)))
        parts.append(samples * gain)
    parts.append(pause("tailSeconds"))
    pcm = np.concatenate(parts).astype("<f4").tobytes()
    subprocess.run([
        "ffmpeg", "-v", "error", "-xerror", "-f", "f32le", "-ar", str(rate), "-ac", "1", "-i", "-",
        "-ar", "48000", "-c:a", "libopus", "-b:a", "32k", "-vbr", "constrained", "-application",
        "voip", "-frame_duration", "20", "-compression_level", "10", "-map_metadata", "-1",
        "-fflags", "+bitexact", "-flags:a", "+bitexact", str(target),
    ], input=pcm, check=True)


def inspect_clip(name, text, path):
    metadata = json.loads(subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries",
        "format=format_name:stream=codec_name,channels,sample_rate", "-of", "json", str(path),
    ]))
    expected = {"codec_name": "opus", "channels": 1, "sample_rate": "48000"}
    if metadata["format"]["format_name"] != "ogg" or metadata["streams"] != [expected]:
        raise ValueError(f"Expected mono Ogg Opus in {path}")
    samples = array.array("f", subprocess.check_output([
        "ffmpeg", "-v", "error", "-xerror", "-i", str(path), "-f", "f32le", "-",
    ]))
    if sys.byteorder == "big":
        samples.byteswap()
    if len(samples) < 48000 or not 0.05 < max(map(abs, samples)) < 1:
        raise ValueError(f"Empty, quiet or clipped audio in {path}")
    if max(map(abs, samples[:4800] + samples[-4800:])) > 0.001:
        raise ValueError(f"Missing opening or closing pause in {path}")
    return {
        "id": name,
        "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
        "textSha256": hashlib.sha256(text.encode("utf-8")).hexdigest(),
        "durationMs": round(len(samples) / 48),
        "voice": PINS["voices"][CAST[name]]["model"],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="Verify audio and metadata without models")
    mode.add_argument("--render", action="store_true", help="Build the unpublished v1 assets")
    parser.add_argument("--download", action="store_true", help="Fetch missing pinned voices when rendering")
    parser.add_argument("--cache", type=Path, default=ROOT / "build/roam-voices")
    args = parser.parse_args()
    notes = scripts()
    manifest = SCENES / "audio.json"
    extras = {p.stem for p in AUDIO.glob("*.ogg")} - notes.keys()
    if extras:
        raise ValueError(f"Unreferenced audio files: {extras}")
    if args.check:
        if args.download:
            parser.error("--download requires --render")
        entries = [inspect_clip(name, text, AUDIO / f"{name}.ogg") for name, text in notes.items()]
        saved = json.loads(manifest.read_bytes())
        if saved != entries:
            changed = [e["id"] for e in entries if e not in saved]
            raise ValueError(f"Stale audio manifest: {changed or 'unexpected entries or order'}")
    else:
        if not args.cache.resolve().is_relative_to((ROOT / "build").resolve()):
            parser.error("Keep the authoring cache under build/")
        directory = args.cache / "models"
        directory.mkdir(parents=True, exist_ok=True)
        models = {key: prepare_model(key, directory, args.download) for key in sorted(set(CAST.values()))}
        # Validate every clip before replacing any asset.
        with tempfile.TemporaryDirectory(dir=args.cache) as temp:
            stage = Path(temp)
            entries = []
            for name, text in notes.items():
                path = stage / f"{name}.ogg"
                render(name, text, models[CAST[name]], path)
                entries.append(inspect_clip(name, text, path))
            if notes != scripts():
                raise ValueError("A voice note changed during rendering. Rerun with the latest scripts.")
            (stage / manifest.name).write_text(json.dumps(entries, indent=2) + "\n", encoding="utf-8")
            AUDIO.mkdir(parents=True, exist_ok=True)
            for path in stage.glob("*.ogg"):
                path.replace(AUDIO / path.name)
            (stage / manifest.name).replace(manifest)
    print(f"Verified {len(entries)} voice notes, {sum(e['durationMs'] for e in entries) / 1000:.1f} seconds")


if __name__ == "__main__":
    main()
