import contextlib
import io
import os
import subprocess
import sys
import unittest
from unittest import mock

from support import RepositoryTest
import check_repository


class CheckRepositoryTest(RepositoryTest):
    def check(self, *args, ref=None):
        """Return the reported errors, or an empty string when the tree passes."""
        errors = io.StringIO()
        with mock.patch.object(check_repository, 'ROOT', self.root), mock.patch.object(sys, 'argv', ['check', *args]), \
                mock.patch.dict(os.environ, {'GITHUB_REF': ref} if ref else {}), \
                contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(errors):
            code = check_repository.main()
        self.assertEqual(code, 1 if errors.getvalue() else 0)
        return errors.getvalue()

    def test_an_older_tag_still_passes_after_a_newer_release(self):
        self.release('0.6.0', 13)
        self.release('0.6.1', 14)
        self.git('checkout', '-q', 'v0.6.0')
        self.assertEqual(self.check(ref='refs/tags/v0.6.0'), '')

    def test_a_tag_must_advance_beyond_its_own_history(self):
        self.release('0.6.0', 13)
        self.release('0.6.1', 12)
        self.assertIn('advance beyond v0.6.0', self.check(ref='refs/tags/v0.6.1'))

    def test_a_code_is_never_reused_even_on_a_parallel_branch(self):
        self.release('0.6.0', 13)
        self.release('0.6.1', 14)
        self.git('checkout', '-q', '-b', 'fix', 'v0.6.0')
        self.release('0.6.2', 14)
        self.assertIn('advance beyond v0.6.1', self.check(ref='refs/tags/v0.6.2'))

    def test_branches_cannot_fall_behind_any_release(self):
        self.release('0.6.0', 13)
        self.release('0.6.1', 14)
        self.git('checkout', '-q', '-b', 'old', 'v0.6.0')
        self.write('notes.txt', 'Later work')
        self.commit()
        self.assertIn('advance beyond v0.6.1', self.check(ref='refs/heads/old'))

    def test_packaging_needs_a_new_version(self):
        self.release('0.6.0', 13)
        self.write('notes.txt', 'Later work')
        self.commit()
        self.assertEqual(self.check(), '')
        self.assertIn('advance beyond v0.6.0', self.check('--release'))

    def test_a_tag_must_be_annotated_and_match_the_version(self):
        self.release('0.6.0', 13, tag=False)
        self.git('tag', 'v0.6.0')
        self.assertIn('must be annotated', self.check(ref='refs/tags/v0.6.0'))
        self.git('tag', '-a', 'v0.7.0', '-m', '0.7.0')
        self.assertIn('Tag does not match', self.check(ref='refs/tags/v0.7.0'))

    def test_a_release_needs_store_notes_in_both_languages(self):
        self.release('0.6.0', 13, tag=False)
        self.assertEqual(self.check('--release'), '')
        self.git('rm', '-q', 'fastlane/metadata/android/ru/changelogs/13.txt')
        self.assertEqual(self.check(), '')
        self.assertEqual(self.check('--release'), 'F-Droid shows no release notes without fastlane/metadata/android/ru/changelogs/13.txt\n')

    def test_the_changelog_needs_the_release_heading(self):
        self.release('0.6.0', 13)
        self.write('CHANGELOG.md', '# Changelog\n\n## Unreleased\n')
        self.assertIn('Changelog lacks', self.check())

    def test_every_spelling_of_the_middle_dot_is_found(self):
        # Assembled from pieces, because this file is checked by the same rule.
        spellings = [chr(0xB7), '\\' + 'u00b7', '\\' + 'xB7', '\\' + 'u{b7}', '&' + 'middot;', '&' + '#183;', '&' + '#xB7;', '%C2' + '%B7']
        self.release('0.6.0', 13)
        for spelling in spellings:
            with self.subTest(ascii(spelling)):
                self.write('notes.txt', f'one\ntwo {spelling} three\n')
                self.commit()
                self.assertIn('Prohibited U+00B7: notes.txt:2', self.check())
        self.write('notes.txt', 'one, two × three\n')
        self.git('mv', 'version.properties', f'version{chr(0xB7)}.properties')
        self.write('version.properties', 'versionName=0.6.0\nversionCode=13\n')
        self.commit()
        self.assertIn('Prohibited U+00B7 in path', self.check())

    def test_the_files_of_a_submodule_belong_to_another_project(self):
        self.release('0.6.0', 13)
        library = self.write('library/notes.txt', chr(0xB7)).parent
        for command in (('init', '-q'), ('add', '-A'), ('commit', '-qm', 'Library')):
            subprocess.run(['git', '-C', library, *command], check=True)
        self.commit()
        self.assertEqual(self.check(), '')

    def test_release_numbers_stay_out_of_the_readmes(self):
        self.release('0.6.0', 13)
        self.write('docs/README.ru.md', 'Скачайте 0.6.0\n')
        self.write('docs/INSTALL.md', 'Export needs 0.5.0 or later.\n')
        self.commit()
        self.assertEqual(self.check(), 'Keep release numbers out of docs/README.ru.md\n')
        self.write('docs/README.ru.md', 'Скачайте приложение\n')
        self.write('docs/INSTALL.md', 'The published 0.5.0 APK has two modes.\n')
        self.assertIn('without its number in docs/INSTALL.md', self.check())

    def test_links_must_lead_to_tracked_files(self):
        self.release('0.6.0', 13)
        self.write('README.md', '[Guide](docs/GUIDE.md#start) and [site](https://example.org)\n')
        self.commit()
        self.assertIn('README.md -> docs/GUIDE.md', self.check())
        self.write('docs/GUIDE.md', 'Start\n')
        self.assertIn('README.md -> docs/GUIDE.md', self.check())
        self.commit()
        self.assertEqual(self.check(), '')

    def test_private_and_generated_files_are_refused(self):
        self.release('0.6.0', 13)
        for path in ('app/release.keystore', 'local.properties', 'app/build/report.txt', '.env.local'):
            self.write(path, 'x')
        self.commit()
        errors = self.check()
        for path in ('app/release.keystore', 'local.properties', 'app/build/report.txt', '.env.local'):
            self.assertIn('Private/generated file tracked: ' + path, errors)

    def test_home_paths_are_refused(self):
        self.release('0.6.0', 13)
        self.write('notes.md', '/' + 'Users/someone/project\n')
        self.commit()
        self.assertIn('Machine-specific home path: notes.md', self.check())


if __name__ == '__main__':
    unittest.main()
