from hashlib import sha256
import json
from pathlib import Path
import struct
import tempfile
import unittest
from unittest import mock
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

import support  # noqa: F401  Puts the release tools on the import path.
import check_apk

ABIS = ('arm64-v8a', 'x86_64')


def elf(alignment=16384, offset=0, address=0):
    header = bytearray(64)
    header[:6] = b'\x7fELF\x02\x01'
    struct.pack_into('<Q', header, 32, 64)
    struct.pack_into('<HH', header, 54, 56, 1)
    return bytes(header) + struct.pack('<IIQQQQQQ', 1, 5, offset, address, address, 1, 1, alignment)


class CheckApkTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        assets = self.folder / 'assets'
        content = json.dumps({'exercises': [{'audioAssetPath': 'audio/listening.ogg'}, {}]}).encode()
        lesson, note = b'{"checks": []}', b'note audio'
        self.assets = {
            'content/seed-v1.json': content,
            'content/bundle-info.json': json.dumps({'sha256': sha256(content).hexdigest(), 'contentVersion': 8}).encode(),
            'lesson_checks/sat.json': lesson,
            'curriculum-v1.json': json.dumps({'version': 1, 'files': {'lesson_checks/sat.json': sha256(lesson).hexdigest()}}).encode(),
            'roam/v1/audio.json': json.dumps([{'id': 'harbour', 'sha256': sha256(note).hexdigest()}]).encode(),
            'audio/roam/v1/harbour.ogg': note,
            'audio/listening.ogg': b'listening audio',
        }
        for path, data in self.assets.items():
            target = assets / path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
        self.entries = {'assets/' + path: data for path, data in self.assets.items()}
        self.entries |= {f'lib/{abi}/libstylish_whisper.so': elf() for abi in ABIS}
        patched = mock.patch.object(check_apk, 'ASSETS', assets)
        patched.start()
        self.addCleanup(patched.stop)

    def verify(self, compressed=()):
        apk = self.folder / 'app.apk'
        with ZipFile(apk, 'w') as archive:
            for name, data in self.entries.items():
                archive.writestr(name, data, ZIP_DEFLATED if name in compressed else ZIP_STORED)
        return check_apk.verify(apk)

    def refused(self, message, **kwargs):
        with self.assertRaisesRegex(ValueError, message):
            self.verify(**kwargs)

    def test_a_complete_package_passes(self):
        result = self.verify()
        self.assertEqual((result['libraries'], result['currentClips'], result['examVersion'], result['bookVersion']), (2, 2, 8, 1))
        self.assertEqual(result['sha256'], sha256((self.folder / 'app.apk').read_bytes()).hexdigest())

    def test_google_play_code_is_refused(self):
        self.entries['classes.dex'] = b'Lcom/google/ai/edge/litertlm/Engine;'
        self.verify()
        self.entries['classes2.dex'] = b'Lcom/google/android/play/core/assetpacks/AssetPackManager;'
        self.refused('classes2.dex: contains com/google/android/play')

    def test_native_libraries_need_16_kib_alignment(self):
        check_apk.verify_elf('good.so', elf(16384))
        check_apk.verify_elf('larger.so', elf(65536, offset=16384, address=65536))
        for name, data in {'4 KiB': elf(4096), 'shifted': elf(16384, offset=4096), 'not ELF': b'MZ' + bytes(120)}.items():
            with self.subTest(name), self.assertRaises(ValueError):
                check_apk.verify_elf(name, data)
        self.entries['lib/x86_64/libstylish_whisper.so'] = elf(4096)
        self.refused('incompatible 16 KiB')

    def test_both_architectures_need_the_speech_library(self):
        self.entries['lib/x86_64/libother.so'] = self.entries.pop('lib/x86_64/libstylish_whisper.so')
        self.refused('x86_64: missing speech library')
        del self.entries['lib/x86_64/libother.so']
        self.refused('ABI mismatch')

    def test_models_and_private_files_are_refused(self):
        for name in ('assets/model.litertlm', 'assets/ggml-base.en.BIN', 'assets/release.keystore', 'assets/study.db'):
            with self.subTest(name):
                self.entries[name] = b'x'
                self.refused('unexpected model or private file')
                del self.entries[name]

    def test_changed_material_is_refused(self):
        for asset in ('content/seed-v1.json', 'lesson_checks/sat.json', 'audio/roam/v1/harbour.ogg', 'audio/listening.ogg'):
            with self.subTest(asset):
                self.entries['assets/' + asset] = self.assets[asset] + b' '
                self.refused('digest mismatch')
                self.entries['assets/' + asset] = self.assets[asset]

    def test_recordings_must_stay_uncompressed(self):
        self.refused('must support openFd', compressed={'assets/audio/listening.ogg'})

    def test_a_local_build_path_is_refused(self):
        self.entries['lib/arm64-v8a/libstylish_whisper.so'] = elf() + str(Path.home() / 'project/ggml.c').encode()
        self.refused('local build path')

    def test_duplicate_entries_are_refused(self):
        self.verify()
        apk = self.folder / 'app.apk'
        with self.assertWarns(UserWarning), ZipFile(apk, 'a') as archive:
            archive.writestr('assets/curriculum-v1.json', b'{}')
        with self.assertRaisesRegex(ValueError, 'Duplicate APK entries'):
            check_apk.verify(apk)


if __name__ == '__main__':
    unittest.main()
