"""A throwaway Git repository for checking the release tools without touching the real one."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

TOOLS = Path(__file__).resolve().parents[1]
PROJECT = TOOLS.parents[1]
sys.path.insert(0, str(TOOLS))


class RepositoryTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name).resolve()
        self.root = self.folder / 'repository'
        self.root.mkdir()
        # Neither the maintainer's Git settings nor the CI reference may leak into a test.
        clean = {k: v for k, v in os.environ.items() if not k.startswith(('GIT_', 'GITHUB_', 'STYLISHSAT_'))}
        clean |= dict(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM='1', GIT_AUTHOR_NAME='Test', GIT_COMMITTER_NAME='Test',
                      GIT_AUTHOR_EMAIL='test@example.invalid', GIT_COMMITTER_EMAIL='test@example.invalid')
        environment = mock.patch.dict(os.environ, clean, clear=True)
        environment.start()
        self.addCleanup(environment.stop)
        self.git('init', '-q')

    def git(self, *args):
        return subprocess.run(['git', '-C', self.root, *args], check=True, capture_output=True, text=True).stdout

    def write(self, path, text):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding='utf-8')
        return target

    def commit(self):
        self.git('add', '-A')
        self.git('commit', '-qm', 'Change')

    def release(self, name, code, tag=True):
        self.write('version.properties', f'versionName={name}\nversionCode={code}\n')
        for language in ('en-US', 'ru'):
            self.write(f'fastlane/metadata/android/{language}/changelogs/{code}.txt', 'Notes\n')
        self.write('CHANGELOG.md', f'# Changelog\n\n## {name} \u2014 2026-01-01\n')
        self.commit()
        if tag:
            self.git('tag', '-a', 'v' + name, '-m', name)
