import re
import unittest

from support import PROJECT


def read(path):
    return (PROJECT / path).read_text(encoding='utf-8')


class BuildVersionsTest(unittest.TestCase):
    """The same SDK parts are named by Gradle, CI, packaging and the guide. They must not drift apart."""

    def test_ci_packaging_and_the_guide_name_the_versions_gradle_uses(self):
        gradle, action, guide = read('app/build.gradle.kts'), read('.github/actions/android-sdk/action.yml'), read('docs/DEVELOPMENT.md')
        ndk = re.search(r'ndkVersion = "([\d.]+)"', gradle)[1]
        cmake = re.search(r'path = file\("src/main/cpp/CMakeLists.txt"\)\s+version = "([\d.]+)"', gradle)[1]
        platform = '.'.join(re.search(r'release\((\d+)\) \{ minorApiLevel = (\d+) \}', gradle).groups())
        tools = re.search(r"build-tools/([\d.]+)'", read('tools/release/package_release.py'))[1]
        for part, version in {'ndk;': ndk, 'cmake;': cmake, 'platforms;android-': platform, 'build-tools;': tools}.items():
            with self.subTest(part):
                self.assertIn(f"'{part}{version}'", action)
                self.assertIn(f"{part}{version}", guide)
        self.assertEqual(set(re.findall(r'/ndk/([\d.]+)|-ndk-([\d.]+)-', action)), {(ndk, ''), ('', ndk)})
        self.assertEqual(set(re.findall(r'/cmake/([\d.]+)|-cmake-([\d.]+)', action)), {(cmake, ''), ('', cmake)})

    def test_every_workflow_uses_the_java_version_of_the_gradle_daemon(self):
        java = re.search(r'^toolchainVersion=(\d+)$', read('gradle/gradle-daemon-jvm.properties'), re.MULTILINE)[1]
        for workflow in (PROJECT / '.github/workflows').glob('*.yml'):
            with self.subTest(workflow.name):
                self.assertEqual(set(re.findall(r"java-version: '(\d+)'", workflow.read_text())), {java})
        self.assertIn(f'JDK {java}', read('docs/DEVELOPMENT.md'))


if __name__ == '__main__':
    unittest.main()
