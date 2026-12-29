#!/usr/bin/env python3
"""Check the actual release payload offline. Signing identity and ZIP alignment are separate gates."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import struct
from zipfile import ZIP_STORED, ZipFile

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets"
ABIS = {"arm64-v8a", "x86_64"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def verify_elf(name, data):
    require(data[:6] == b"\x7fELF\x02\x01", f"{name}: expected little-endian ELF64")
    table = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    segments = [struct.unpack_from("<IIQQQQQQ", data, table + i * size) for i in range(count)]
    loads = [segment for segment in segments if segment[0] == 1]
    require(loads and all(segment[-1] >= 16384 and (segment[2] - segment[3]) % 16384 == 0 for segment in loads),
            f"{name}: incompatible 16 KiB LOAD alignment")


def verify(path):
    with ZipFile(path) as apk:
        names = apk.namelist()
        require(len(names) == len(set(names)), "Duplicate APK entries")
        libraries = [n for n in names if n.startswith("lib/") and n.endswith(".so")]
        require({n.split("/")[1] for n in libraries} == ABIS, "APK ABI mismatch")
        for abi in ABIS:
            require(f"lib/{abi}/libstylish_whisper.so" in libraries, f"{abi}: missing speech library")
        home = (Path.home().as_posix().rstrip("/") + "/").encode()
        for name in names:
            if name == "DebugProbesKt.bin":  # Tiny JVM class shipped by kotlinx.coroutines.
                require(apk.getinfo(name).file_size < 16384 and apk.read(name).startswith(b"\xca\xfe\xba\xbe"),
                        "Unexpected Kotlin probes payload")
                continue
            require(not name.lower().endswith((".onnx", ".litertlm", ".gguf", ".tflite", ".safetensors",
                                               ".bin", ".jks", ".p12", ".keystore", ".db", ".log")),
                    f"{name}: unexpected model or private file")
            if name in libraries:
                data = apk.read(name)
                verify_elf(name, data)
                require(home == b"/" or home not in data, f"{name}: local build path in release")

            # F-Droid refuses these proprietary libraries. They came in through other dependencies before.
            if name.endswith(".dex"):
                code = apk.read(name)
                for package in (b"Lcom/google/android/gms/", b"Lcom/google/android/play/"):
                    require(package not in code, f"{name}: contains {package[1:-1].decode()}")

        def checked(asset, digest=None):
            raw = apk.read("assets/" + asset)
            expected = digest or sha256((ASSETS / asset).read_bytes()).hexdigest()
            require(sha256(raw).hexdigest() == expected, f"{asset}: APK digest mismatch")
            return raw

        bank = json.loads(checked("content/bundle-info.json"))
        content = json.loads(checked("content/seed-v1.json", bank["sha256"]))
        manifest = json.loads(checked("curriculum-v1.json"))
        for asset, digest in manifest["files"].items():
            checked(asset, digest)
        notes = json.loads(apk.read("assets/roam/v1/audio.json"))
        clips = {f"audio/roam/v1/{note['id']}.ogg": note["sha256"] for note in notes}
        for exercise in content["exercises"]:
            for key in ("audioAssetPath", "sampleAudioAssetPath"):
                if exercise.get(key):
                    clips[exercise[key]] = None
        for audio, digest in clips.items():
            checked(audio, digest)
            require(apk.getinfo("assets/" + audio).compress_type == ZIP_STORED, f"{audio}: must support openFd")
    return {"libraries": len(libraries), "currentClips": len(clips), "examVersion": bank["contentVersion"],
            "bookVersion": manifest["version"], "sha256": sha256(path.read_bytes()).hexdigest()}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    print(json.dumps(verify(parser.parse_args().apk)))
