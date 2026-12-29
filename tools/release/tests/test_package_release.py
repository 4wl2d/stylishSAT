import json
import os
import shutil
import subprocess
import sys
import unittest
from hashlib import sha256

from support import PROJECT, TOOLS, RepositoryTest
from package_release import CERTIFICATE_SHA256, check_signer

OTHER = 'ab' * 32
RECIPE = 'fdroid/com.tomilov.stylishsat.yml'

# Stand-ins that keep the arguments and output layout of Gradle and the Android build tools.
GRADLEW = '''#!/usr/bin/env python3
import os, sys
from pathlib import Path
with open(os.environ['FAKE_LOG'], 'a') as log:
    log.write(' '.join(sys.argv[1:]) + '\\n')
if not Path('app/src/main/cpp/library/source.c').is_file():
    sys.exit('The submodule is missing')
edition = next(a.split('=')[1] for a in sys.argv if a.startswith('-Pedition='))
if os.environ.get('FAKE_FAILURE'):
    sys.exit('Tests failed')
for path in ('app/build/outputs/apk/release/app-release-unsigned.apk',
             'app/build/outputs/apk/androidTest/release/app-release-androidTest.apk',
             'app/build/test-results/testReleaseUnitTest/a.xml', 'storage/build/test-results/testReleaseUnitTest/b.xml',
             'learning/build/test-results/test/c.xml', 'app/build/reports/lint-results-release.xml',
             'storage/build/reports/lint-results-release.xml'):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text(edition + ' ' + path)
'''
ZIPALIGN = '''#!/usr/bin/env python3
import shutil, sys
if '-c' not in sys.argv:
    shutil.copy(sys.argv[-2], sys.argv[-1])
'''
APKSIGNER = '''#!/usr/bin/env python3
import os, sys
from pathlib import Path
if sys.argv[1] == 'sign':
    Path(sys.argv[sys.argv.index('--out') + 1]).write_text(Path(sys.argv[-1]).read_text() + ' signed')
else:
    print('Verifies\\nV3.0 Signer: certificate SHA-256 digest: ' + os.environ['FAKE_CERTIFICATE'])
'''
AAPT2 = '''#!/usr/bin/env python3
print("package: name='com.tomilov.stylishsat' versionCode='15' versionName='0.7.0'\\nminSdkVersion:'29'\\ntargetSdkVersion:'37'")
'''


class PackageReleaseTest(RepositoryTest):
    def setUp(self):
        super().setUp()
        for tool in ('check_repository.py', 'package_release.py'):
            shutil.copy(TOOLS / tool, self.write('tools/release/' + tool, ''))
        self.write('tools/release/check_apk.py', '')
        self.write('tools/content/validate_bank.py', 'import sys\nopen(sys.argv[2], "w").write("{}")\n')
        self.write('gradlew', GRADLEW).chmod(0o755)
        self.write('.gitignore', '**/build/\n__pycache__/\n')
        shutil.copy(TOOLS / RECIPE, self.write('tools/release/' + RECIPE, ''))
        self.submodule()
        self.release('0.7.0', 15, tag=False)
        build_tools = self.folder / 'sdk/build-tools/37.0.0'
        build_tools.mkdir(parents=True)
        for name, text in dict(zipalign=ZIPALIGN, apksigner=APKSIGNER, aapt2=AAPT2).items():
            (build_tools / name).write_text(text)
            (build_tools / name).chmod(0o755)
        self.log = self.folder / 'gradle.log'
        self.environment = dict(os.environ, ANDROID_HOME=str(self.folder / 'sdk'), FAKE_LOG=str(self.log),
                                FAKE_CERTIFICATE=CERTIFICATE_SHA256)
        for variable, name in (('STYLISHSAT_KEYSTORE', 'key'), ('STYLISHSAT_STORE_PASSWORD_FILE', 'password')):
            (self.folder / name).write_text('not a real secret')
            (self.folder / name).chmod(0o600)
            self.environment[variable] = str(self.folder / name)

    def submodule(self):
        """A library pinned by commit, as whisper.cpp is. Its later, uncommitted change must not reach a release."""
        path = 'app/src/main/cpp/library'
        source = self.write(path + '/source.c', 'int committed;')
        subprocess.run(['git', '-C', source.parent, 'init', '-q'], check=True)
        subprocess.run(['git', '-C', source.parent, 'add', '-A'], check=True)
        subprocess.run(['git', '-C', source.parent, 'commit', '-qm', 'Library'], check=True)
        self.write('.gitmodules', f'[submodule "{path}"]\n\tpath = {path}\n\turl = https://example.invalid/library\n')

    def package(self, **environment):
        return subprocess.run([sys.executable, 'tools/release/package_release.py'], cwd=self.root, capture_output=True,
                              text=True, env=self.environment | environment)

    def packages(self):
        folder = self.root / 'build/release'
        return sorted(p.name for p in folder.iterdir()) if folder.exists() else []

    def test_a_complete_package_has_matching_checksums_and_provenance(self):
        result = self.package()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.packages(), ['0.7.0'])
        out = self.root / 'build/release/0.7.0'
        names = ['stylishsat-0.7.0.apk', 'stylishsat-0.7.0-fdroid.apk']
        github, fdroid = ((out / name).read_bytes() for name in names)
        self.assertTrue(github.startswith(b'github ') and fdroid.startswith(b'fdroid '))
        self.assertEqual((out / 'SHA256SUMS').read_text(),
                         ''.join(f'{sha256(apk).hexdigest()}  {name}\n' for apk, name in zip((github, fdroid), names)))
        provenance = json.loads((out / 'provenance.json').read_text())
        commit = self.git('rev-parse', 'HEAD').strip()
        self.assertEqual((provenance['versionName'], provenance['versionCode'], provenance['commit'], provenance['minSdk']),
                         ('0.7.0', 15, commit, 29))
        for entry, apk, name in ((provenance, github, names[0]), (provenance['fdroid'], fdroid, names[1])):
            self.assertEqual((entry['apk'], entry['bytes'], entry['sha256']), (name, len(apk), sha256(apk).hexdigest()))
            self.assertIn(CERTIFICATE_SHA256, entry['signature'])
            self.assertEqual(entry['unsignedSha256'], sha256(apk.removesuffix(b' signed')).hexdigest())
        for edition in ('github', 'fdroid'):
            self.assertTrue((out / f'instrumentation-{edition}.apk').is_file())
            self.assertEqual(len(list((out / 'validation' / edition).iterdir())), 5)
        self.assertTrue((out / 'validation/content.json').is_file())
        self.assertEqual(self.log.read_text().count('--no-build-cache'), 2)
        recipe = (out / 'com.tomilov.stylishsat.yml').read_text()
        self.assertIn(f'  - versionName: 0.7.0\n    versionCode: 15\n    commit: {commit}\n', recipe)
        self.assertIn('CurrentVersion: 0.7.0\nCurrentVersionCode: 15\n', recipe)
        self.assertIn('AllowedAPKSigningKeys: ' + CERTIFICATE_SHA256, recipe)

    def test_a_failed_build_leaves_nothing_and_can_be_repeated(self):
        self.assertNotEqual(self.package(FAKE_FAILURE='1').returncode, 0)
        self.assertEqual(self.packages(), [])
        result = self.package()
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_a_finished_package_is_never_replaced(self):
        self.assertEqual(self.package().returncode, 0)
        apk = self.root / 'build/release/0.7.0/stylishsat-0.7.0.apk'
        before = apk.stat().st_mtime_ns
        self.assertIn('Output already exists', self.package().stderr)
        self.assertEqual(apk.stat().st_mtime_ns, before)

    def test_another_certificate_leaves_no_package(self):
        self.assertIn('official certificate', self.package(FAKE_CERTIFICATE=OTHER).stderr)
        self.assertEqual(self.packages(), [])

    def test_a_tagged_version_is_not_built_again(self):
        self.git('tag', '-a', 'v0.7.0', '-m', '0.7.0')
        self.assertIn('already tagged', self.package().stderr)


class CheckSignerTest(unittest.TestCase):
    def line(self, digest, signer='V3.0 Signer'):
        return f'{signer}: certificate SHA-256 digest: {digest}\n{signer}: public key SHA-256 digest: {OTHER}\n'

    def test_the_official_certificate_passes_for_every_scheme(self):
        check_signer(self.line(CERTIFICATE_SHA256))
        check_signer(self.line(CERTIFICATE_SHA256, 'V2 Signer') + self.line(CERTIFICATE_SHA256))

    def test_other_missing_and_additional_certificates_are_refused(self):
        for output in (self.line(OTHER), '', self.line(CERTIFICATE_SHA256) + self.line(OTHER, 'Signer #2')):
            with self.subTest(output), self.assertRaises(RuntimeError):
                check_signer(output)

    def test_the_published_fingerprint_is_the_enforced_one(self):
        self.assertIn(CERTIFICATE_SHA256, (PROJECT / 'docs/RELEASE_VALIDATION.md').read_text())


if __name__ == '__main__':
    unittest.main()
