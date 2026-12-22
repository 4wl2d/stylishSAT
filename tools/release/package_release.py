#!/usr/bin/env python3
"""Build an immutable Git export and sign an APK without publishing or exposing secrets."""
from pathlib import Path
import hashlib
import json
import os
import re
import shutil
import subprocess
import tarfile
import tempfile
from check_repository import ROOT, git, version

# Every official installation carries this certificate. Android refuses an update signed with another one.
CERTIFICATE_SHA256 = 'c51f1787d42609ce87844064db0dfd2fd4f7de21911b57510e841c8295e1f625'


def run(*args, cwd=ROOT, capture=False):
    result = subprocess.run(list(map(str, args)), cwd=cwd, check=True,
                            stdout=subprocess.PIPE if capture else None, text=True)
    return result.stdout if capture else None


def check_signer(output):
    """Accept `apksigner verify --print-certs` output only for the one official certificate."""
    found = sorted(set(re.findall(r'certificate SHA-256 digest: (\S+)', output)))
    if found != [CERTIFICATE_SHA256]:
        raise RuntimeError('APK is not signed with the official certificate alone: ' + (', '.join(found) or 'none found'))


def main():
    if git('status', '--porcelain'):
        raise RuntimeError('Commit the intended public tree before packaging')
    run('python3', ROOT / 'tools/release/check_repository.py', '--release')
    name, code = version((ROOT / 'version.properties').read_text())
    if git('tag', '--list', 'v' + name):
        raise RuntimeError('This version is already tagged; never rebuild a published release')
    commit = git('rev-parse', 'HEAD')
    sdk = Path(os.environ['ANDROID_HOME'])
    signing_key = Path(os.environ['STYLISHSAT_KEYSTORE']).resolve()
    password_file = Path(os.environ['STYLISHSAT_STORE_PASSWORD_FILE']).resolve()
    alias = os.environ.get('STYLISHSAT_KEY_ALIAS', 'stylishsat')
    for p in (signing_key, password_file):
        if not p.is_file() or p.is_relative_to(ROOT):
            raise RuntimeError('Signing files must exist outside the repository')
        if os.name != 'nt' and p.stat().st_mode & 0o077:
            raise RuntimeError('Signing files must be readable only by their owner')
    build_tools = sdk / 'build-tools/37.0.0'
    release = ROOT / 'build/release' / name
    if release.exists():
        raise RuntimeError('Output already exists; preserve it and choose a new clean checkout')
    release.parent.mkdir(parents=True, exist_ok=True)
    # The package appears under its final name only when every step below has passed.
    with tempfile.TemporaryDirectory(prefix='stylishsat-release-') as tmp, \
            tempfile.TemporaryDirectory(prefix=f'.{name}-', dir=release.parent) as staging:
        tmp, out = Path(tmp), Path(staging) / name
        out.mkdir()
        apk = out / f'stylishsat-{name}.apk'
        archive = tmp / 'source.tar'
        run('git', 'archive', '--format=tar', f'--output={archive}', commit)
        source = tmp / 'source'
        source.mkdir()
        with tarfile.open(archive) as tar:
            tar.extractall(source, filter='data')
        (source / 'build').mkdir()
        run('python3', 'tools/content/validate_bank.py', '--report', 'build/content-validation.json', cwd=source)
        run('./gradlew', ':app:testReleaseUnitTest', ':app:lintRelease', ':storage:lintRelease', ':app:assembleRelease',
            ':app:assembleReleaseAndroidTest', '-PtestBuildType=release', '--no-build-cache', '--max-workers=2',
            '--console=plain', cwd=source)
        aligned = tmp / 'aligned.apk'
        unsigned = source / 'app/build/outputs/apk/release/app-release-unsigned.apk'
        run(build_tools / 'zipalign', '-P', '16', '4', unsigned, aligned)

        def sign(input_apk, output_apk):
            run(build_tools / 'apksigner', 'sign', '--ks', signing_key, '--ks-key-alias', alias,
                '--ks-pass', 'file:' + str(password_file), '--v4-signing-enabled', 'false',
                '--out', output_apk, input_apk)

        sign(aligned, apk)
        signature = run(build_tools / 'apksigner', 'verify', '--verbose', '--print-certs', apk, capture=True)
        check_signer(signature)
        run('python3', 'tools/release/check_apk.py', apk, cwd=source)
        # Test APK is kept locally for release instrumentation; never publish it.
        sign(source / 'app/build/outputs/apk/androidTest/release/app-release-androidTest.apk',
             out / 'instrumentation.apk')
        validation = out / 'validation'
        validation.mkdir()
        shutil.copytree(source / 'app/build/test-results/testReleaseUnitTest', validation / 'unit-tests')
        shutil.copytree(source / 'storage/build/test-results/testReleaseUnitTest', validation / 'storage-tests')
        shutil.copytree(source / 'learning/build/test-results/test', validation / 'learning-tests')
        shutil.copy(source / 'app/build/reports/lint-results-release.xml', validation / 'lint.xml')
        shutil.copy(source / 'storage/build/reports/lint-results-release.xml', validation / 'storage-lint.xml')
        shutil.copy(source / 'build/content-validation.json', validation / 'content.json')
        run(build_tools / 'zipalign', '-c', '-P', '16', '4', apk)
        metadata = run(build_tools / 'aapt2', 'dump', 'badging', apk, capture=True)
        if "application-debuggable" in metadata or f"versionCode='{code}'" not in metadata or f"versionName='{name}'" not in metadata:
            raise RuntimeError('APK version or debuggability mismatch')
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        (out / 'SHA256SUMS').write_text(f'{digest}  {apk.name}\n')
        (out / 'provenance.json').write_text(json.dumps(dict(versionName=name, versionCode=code,
            commit=commit, apk=apk.name, bytes=apk.stat().st_size, sha256=digest,
            signature=signature, source='git archive HEAD; no ignored or untracked build inputs'), indent=2)+'\n')
        out.rename(release)
    print(f'Verified signed APK: {release / apk.name}\nSHA-256: {digest}\nSource: {commit}')


if __name__ == '__main__':
    main()
