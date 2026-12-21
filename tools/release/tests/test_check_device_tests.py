import contextlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest import mock

import support  # noqa: F401  Puts the release tools on the import path.
import check_device_tests

DATA, UI = check_device_tests.PACKAGES


class CheckDeviceTestsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.sources, self.results = Path(folder.name) / 'java', Path(folder.name) / 'results/debug'
        self.results.mkdir(parents=True)
        for package, tests in ((DATA, 2), (UI, 1)):
            target = self.sources / package.replace('.', '/')
            target.mkdir(parents=True)
            body = ''.join(f'    @Test fun case{i}() = Unit\n' for i in range(tests))
            (target / 'SampleTest.kt').write_text(f'import org.junit.Test\nclass SampleTest {{\n{body}}}\n')
        patched = mock.patch.object(check_device_tests, 'SOURCES', self.sources)
        patched.start()
        self.addCleanup(patched.stop)

    def problems(self, **suites):
        for name, (package, *outcomes) in suites.items():
            cases = ''.join(f'<testcase name="case{i}" classname="{package}.SampleTest">{outcome}</testcase>'
                            for i, outcome in enumerate(outcomes))
            (self.results / f'TEST-{name}.xml').write_text(f'<testsuite>{cases}</testsuite>')
        with contextlib.redirect_stdout(io.StringIO()):
            return check_device_tests.problems(self.results.parent)

    def test_a_complete_run_passes(self):
        self.assertEqual(self.problems(data=(DATA, '', ''), ui=(UI, '')), [])

    def test_failures_and_skips_are_named(self):
        found = self.problems(data=(DATA, '<failure>Expected 1</failure>', '<skipped/>'), ui=(UI, '<error/>'))
        self.assertEqual(found, [f'failure: {DATA}.SampleTest.case0', f'skipped: {DATA}.SampleTest.case1', f'error: {UI}.SampleTest.case0'])

    def test_a_shortened_or_empty_run_fails(self):
        self.assertEqual(self.problems(data=(DATA, ''), ui=(UI, '')), [f'incomplete run: {DATA}'])
        self.assertEqual(self.problems(data=(DATA,), ui=(UI,)), [f'incomplete run: {DATA}', f'incomplete run: {UI}'])


if __name__ == '__main__':
    unittest.main()
