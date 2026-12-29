#!/usr/bin/env python3
"""Validate the public Git tree and app/release version contract (stdlib only)."""
from pathlib import Path, PurePosixPath
import os
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]


# Include source escapes, HTML entities and percent-encoded UTF-8, even in new text formats.
MIDDLE_DOT = re.compile(
    chr(0xB7) + r'|\\(?:u0{2,6}b7|xb7|[ux]\{0*b7\}|N\{MIDDLE DOT\})'
    r'|&(?:middot|centerdot|#0*183|#x0*b7);|%c2%[b]7',
    re.IGNORECASE,
)


def git(*args):
    return subprocess.check_output(['git', '-C', str(ROOT), *args], text=True).strip()


def version(text):
    values = dict(line.split('=', 1) for line in text.splitlines() if line and not line.startswith('#'))
    name, code = values['versionName'], int(values['versionCode'])
    if not re.fullmatch(r'(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-(alpha|beta|rc)\.[1-9]\d*)?', name):
        raise ValueError('versionName must be MAJOR.MINOR.PATCH or an alpha/beta/rc.N')
    if not 1 <= code <= 2_100_000_000:
        raise ValueError('versionCode is outside Android limits')
    return name, code


def main():
    name, code = version((ROOT / 'version.properties').read_text())
    errors = []
    paths = git('ls-files', '-z').split('\0')
    # A submodule is one pinned commit here. Its files belong to its own project.
    submodules = {line.split('\t', 1)[1] for line in git('ls-files', '--stage').splitlines() if line.startswith('160000 ')}
    paths = [p for p in paths if p and p not in submodules]
    if not paths:
        raise ValueError('No tracked files; stage the intended public tree first')
    forbidden_parts = {'.idea', '.gradle', '.kotlin', '.local', '.local-models', 'build', '.cxx',
                       '.externalNativeBuild', '__pycache__', '.venv', 'outputs', 'artifacts'}
    forbidden_suffixes = {'.apk', '.aab', '.jks', '.keystore', '.p12', '.pem', '.log', '.csv', '.litertlm'}
    total = 0
    for relative in paths:
        p = ROOT / relative
        parts = PurePosixPath(relative).parts
        if forbidden_parts.intersection(parts) or p.suffix in forbidden_suffixes or p.name in {'local.properties', 'keystore.properties'} or p.name.startswith('.env'):
            errors.append('Private/generated file tracked: ' + relative)
        if p.is_symlink() or not p.is_file():
            errors.append('Tracked path must be a regular file: ' + relative)
            continue
        total += p.stat().st_size
        if p.stat().st_size > 10 * 1024 * 1024:
            errors.append('File exceeds 10 MiB public-source budget: ' + relative)
        if MIDDLE_DOT.search(relative):
            errors.append('Prohibited U+00B7 in path: ' + relative)
        data = p.read_bytes()
        if b'\0' in data:  # Binary assets, including screenshots, need visual review.
            continue
        text = data.decode('utf-8')
        match = MIDDLE_DOT.search(text)
        if match:
            line = text.count('\n', 0, match.start()) + 1
            errors.append(f'Prohibited U+00B7: {relative}:{line}')
        if relative in {'README.md', 'docs/README.ru.md'} and re.search(r'\b[vV]?\d+\.\d+\.\d+\b', text):
            errors.append('Keep release numbers out of ' + relative)
        if relative == 'docs/INSTALL.md' and re.search(r'\b\d+\.\d+\.\d+ (?:APK|source build)\b', text):
            errors.append('Describe the latest release without its number in ' + relative)
        if p.suffix in {'.md', '.kt', '.kts', '.py', '.json', '.yml', '.yaml', '.xml', '.properties'}:
            if re.search(r'/(?:Users|home)/[A-Za-z0-9_.-]+/', text):
                errors.append('Machine-specific home path: ' + relative)
            if p.suffix == '.md':
                for target in re.findall(r'\]\(([^)]+)\)', text) + re.findall(r'(?:src|href)="([^"]+)"', text):
                    target = target.split('#', 1)[0]
                    if not target or '://' in target or target.startswith('mailto:'):
                        continue
                    resolved = (p.parent / target).resolve()
                    try:
                        linked = resolved.relative_to(ROOT).as_posix()
                    except ValueError:
                        errors.append('Link escapes repository: ' + relative)
                        continue
                    if linked not in paths and not resolved.is_dir():
                        errors.append(f'Link to untracked/missing file: {relative} -> {target}')
    if not re.search(r'^## ' + re.escape(name) + r' — \d{4}-\d{2}-\d{2}$', (ROOT / 'CHANGELOG.md').read_text(), re.M):
        errors.append('Changelog lacks the exact release version/date heading')
    if '--release' in sys.argv:
        for language in ('en-US', 'ru'):
            notes = f'fastlane/metadata/android/{language}/changelogs/{code}.txt'
            if notes not in paths:
                errors.append('F-Droid shows no release notes without ' + notes)
    ref = os.environ.get('GITHUB_REF', '')
    on_tag = ref.startswith('refs/tags/')
    if on_tag and ref != 'refs/tags/v' + name:
        errors.append('Tag does not match version.properties')
    if on_tag and git('cat-file', '-t', ref) != 'tag':
        errors.append('Release tags must be annotated')
    history = set(git('tag', '--merged', 'HEAD', '--list', 'v*').splitlines())
    for tag in git('tag', '--list', 'v*').splitlines():
        if git('rev-list', '-n', '1', tag) == git('rev-parse', 'HEAD'):
            if tag != 'v' + name and on_tag:
                errors.append('HEAD has a different release tag: ' + tag)
            continue
        try:
            previous_name, previous_code = version(git('show', tag + ':version.properties'))
        except (subprocess.CalledProcessError, ValueError, KeyError):
            errors.append('Cannot validate prior release version: ' + tag)
            continue
        # Checking an older tag again is fine once later releases exist. Reusing a name or code never is.
        behind = previous_code > code and (tag in history or not on_tag)
        reused = (on_tag or '--release' in sys.argv) and (previous_name == name or previous_code == code)
        if behind or reused:
            errors.append('Version/name must advance beyond ' + tag)
    if errors:
        print('\n'.join(errors), file=sys.stderr)
        return 1
    print(f'PASS: {len(paths)} public files, {total / 1024**2:.1f} MiB; version {name}, code {code}')
    return 0


if __name__ == '__main__':
    sys.exit(main())
