#!/usr/bin/env python3
"""Offline checks for the independent Free Roam book and the exam lesson checks."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import unicodedata
from collections import Counter

from validate_pilot import ASSETS, bilingual, require

MANIFEST = ASSETS / 'curriculum-v1.json'
DISTRICTS = ('harbour', 'market', 'streets', 'studio', 'radio', 'square')
KINDS = ('choose', 'gap', 'read', 'listen', 'repair', 'reply', 'transfer', 'recall', 'write', 'speak')
CHOICES = {'choose', 'read', 'listen', 'reply', 'transfer'}
TYPED = {'gap', 'repair', 'recall'}


def normalized(value):
    return ' '.join(unicodedata.normalize('NFKC', value).lower().replace('’', "'").replace('‘', "'").split())


def exact(obj, keys, where):
    require(isinstance(obj, dict) and obj.keys() == set(keys), f'{where}: expected {keys}')


def validate_task(task, where):
    kind = task['kind']
    required = {'kind', 'prompt', 'hint', 'why'}
    require(task['prompt'].strip(), f'{where}: empty prompt')
    for key in ('hint', 'why'):
        bilingual(task[key], f'{where}.{key}')
    if kind in CHOICES:
        required.update({'key', 'options'})
        options = task['options']
        require(len(options) == 3 and task['key'] in options, f'{where}: expected three options and a key')
        require(len({normalized(v) for v in options if v.strip()}) == 3, f'{where}: duplicate or empty option')
    elif kind in TYPED:
        required.add('key')
        if 'also' in task:
            required.add('also')
        keys = [task['key'], *task.get('also', [])]
        require(all(1 <= len(v.split()) <= 4 for v in keys), f'{where}: require a short constrained answer')
        require(len({normalized(v) for v in keys}) == len(keys), f'{where}: redundant accepted answer')
    else:
        required.update({'sample', 'checks'})
        require(task['sample'].strip() and len(task['checks']) == 2, f'{where}: sample and two self-checks required')
        for check in task['checks']:
            bilingual(check, where)
    if kind in ('read', 'listen'):
        required.add('text')
        low, high = (35, 100) if kind == 'read' else (25, 55)
        require(low <= len(task['text'].split()) <= high, f'{where}: passage length')
    exact(task, required, where)


def lesson_hash(lesson):
    strings = [lesson['id'], lesson['skillId']]
    for field in ('title', 'body', 'workedExample'):
        strings.extend(lesson[field][lang] for lang in ('en', 'ru'))
    return hashlib.sha256('\x00'.join(strings).encode()).hexdigest()


def validate(pack, read, sha, write_manifest=False):
    hashes = {}

    def asset(path):
        hashes[path] = sha(ASSETS / path)
        return read(ASSETS / path)

    # A lesson check must never draw its stem or options from held-out assessment material.
    reserved = {normalized(text) for e in pack['exercises'] for text in
                [e['prompt'], e.get('passage'), e.get('transcript')] if text}
    prompts = set()
    bindings = {}
    for exam in ('sat', 'ielts'):
        checks = asset(f'lesson_checks/{exam}-v1.json')
        lessons = {item['id']: item for item in pack['lessons'] if item['skillId'].startswith(exam + '_')}
        require(len(checks) == len(lessons) == 24, f'{exam}: every original lesson needs a check')
        for check in checks:
            key = check['lessonId']
            exact(check, {'lessonId', 'prompt', 'choices', 'correct'}, key)
            require(key in lessons and key not in bindings, f'{key}: unexpected or duplicate lesson ID')
            bindings[key] = lesson_hash(lessons[key])
            prompt = normalized(check['prompt'])
            require(prompt and prompt not in reserved and prompt not in prompts, f'{key}: reused question')
            prompts.add(prompt)
            require(len(check['choices']) == 3 and type(check['correct']) is int and 0 <= check['correct'] < 3,
                    f'{key}: answer index or choices')
            options = set()
            for choice in check['choices']:
                exact(choice, {'text', 'feedback'}, key)
                bilingual(choice['feedback'], key)
                option = normalized(choice['text'])
                require(option and option not in reserved and option not in options, f'{key}: reused choice')
                options.add(option)

    audio = asset('roam/v1/audio.json')
    clips = {clip['id']: clip for clip in audio}
    require(len(audio) == len(clips) == 36, 'Expected one voice note per scene')
    counts = Counter()
    scene_ids = set()
    for district in DISTRICTS:
        scenes = asset(f'roam/v1/{district}.json')
        require(len(scenes) == 6, district + ': expected six scenes')
        for scene in scenes:
            name = scene['id']
            exact(scene, {'id', 'title', 'goal', 'phrase', 'notice', 'example', 'insight', 'tasks'}, name)
            require(re.fullmatch(district + r'(?:-[a-z0-9]+)+', name) and name not in scene_ids, 'Invalid scene ' + name)
            scene_ids.add(name)
            for key in ('title', 'goal', 'notice', 'insight'):
                bilingual(scene[key], f'{name}.{key}')
            require(scene['example'].strip() and scene['phrase'].strip(), f'{name}: missing usage or example')
            require(tuple(t['kind'] for t in scene['tasks']) == KINDS, f'{name}: activity coverage or order')
            for task in scene['tasks']:
                kind = task['kind']
                counts[kind] += 1
                validate_task(task, f'{name}.{kind}')
                prompt = normalized(task['prompt'])
                require(prompt not in reserved and prompt not in prompts, f'{name}: reused prompt {prompt}')
                prompts.add(prompt)
                if 'text' in task:
                    require(normalized(task['text']) not in reserved, name + ': reused source')
                    reserved.add(normalized(task['text']))
                if kind != 'listen':
                    continue
                clip = clips[name]
                exact(clip, {'id', 'sha256', 'textSha256', 'durationMs', 'voice'}, name)
                file = ASSETS / f'audio/roam/v1/{name}.ogg'
                require(sha(file) == clip['sha256'] and file.read_bytes()[:4] == b'OggS', name + ': audio integrity')
                require(clip['textSha256'] == hashlib.sha256(task['text'].encode()).hexdigest(), name + ': script changed')
                require(clip['voice'] and 1_000 < clip['durationMs'] < 90_000, name + ': voice metadata')
    require({f.stem for f in (ASSETS / 'audio/roam/v1').glob('*.ogg')} == scene_ids, 'Unexpected audio file')
    manifest = {'version': 1, 'files': hashes, 'lessons': bindings}
    if write_manifest:
        MANIFEST.write_text(json.dumps(manifest, ensure_ascii=False, indent=2, sort_keys=True) + '\n')
    require(read(MANIFEST) == manifest, 'Curriculum changed. Version published material before updating its manifest.')
    return {'bookVersion': 1, 'scenes': len(scene_ids), 'activities': sum(counts.values()), 'byKind': dict(counts),
            'voiceNotes': len(clips), 'lessonChecks': len(bindings), 'manifestSha256': sha(MANIFEST)}


if __name__ == '__main__':
    from validate_bank import read, sha

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--write-manifest', action='store_true', help='For authoring the unpublished v1 only')
    args = parser.parse_args()
    print(json.dumps(validate(read(ASSETS / 'content/seed-v1.json'), read, sha, args.write_manifest)))
