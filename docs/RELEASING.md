# Releasing

The first installable GitHub Release is 0.3.1 (Android code 10). The earlier public v0.3.0 source tag is preserved. Read [VERSIONING.md](VERSIONING.md). Publishing a release is a maintainer operation; a normal CI run cannot access the signing key.

1. Finalize CHANGELOG.md, increment both fields in version.properties, write the store notes `fastlane/metadata/android/{en-US,ru}/changelogs/VERSION_CODE.txt` (at most 500 characters each), update user documentation and run the [required checks](DEVELOPMENT.md#checks).
2. Review the exact staged tree and run `python3 tools/release/check_repository.py`. CI scans the whole history with Gitleaks, but a pushed secret is already public. Run `gitleaks git . --config .gitleaks.toml --redact` before the first push. Commit on a release-preparation branch, push it and open a pull request to main. Merge only after the required checks pass, then wait for the CI workflow on the resulting main commit to pass.
3. From a clean checkout of that passing main commit, fetch the remote tags before package validation using the commands below, then build and sign. Keep keystore and password files outside the repository, readable only by the maintainer. Never use a debug key or generate a replacement for an existing release key. The script ends with the checksum of the F-Droid edition before signing. Compare it with the one in the summary of the CI job `F-Droid edition` for the same commit. If they differ, F-Droid cannot publish this version, and a published release cannot be corrected, so find the cause first.
4. The package script stops unless the APK carries the official certificate recorded in [RELEASE_VALIDATION.md](RELEASE_VALIDATION.md#signing-identity). Install each signed APK on a dedicated Android test device or emulator and identify the exact target. Test launch, lessons, practice, audio, saved drafts and restart. For native/AI changes, rerun the relevant optional-model suite. Record exact APK hashes and evidence boundaries in release notes; do not attribute old benchmarks to a new APK.
5. Create an annotated `v<versionName>` tag on that commit and push it. Wait for the tag CI to pass. Use `gh release create TAG stylishsat-VERSION.apk stylishsat-VERSION-fdroid.apk SHA256SUMS provenance.json --verify-tag --draft --title 'StylishSAT VERSION' --notes-file NOTES` to prepare the exact assets and notes, inspect them, then publish with `gh release edit TAG --draft=false --latest`. All four files must be in the draft, because GitHub locks the assets of a published release. For `-alpha.N`, `-beta.N` and `-rc.N`, add `--prerelease --latest=false` when creating the draft and publish with `gh release edit TAG --draft=false --prerelease --latest=false` instead.
6. Read back the release and tag, download the published APKs, SHA256SUMS and provenance.json and verify their consistency with the tested APK and tagged source commit. Never replace published assets. Fixes use a new version/code/tag.

```sh
git fetch origin --tags
git submodule update --init
export ANDROID_HOME=/path/to/android-sdk
export STYLISHSAT_KEYSTORE=/private/path/release.p12
export STYLISHSAT_STORE_PASSWORD_FILE=/private/path/password.txt
export STYLISHSAT_KEY_ALIAS=stylishsat
python3 tools/release/package_release.py
```

The script requires a clean tracked tree, validates it, runs content checks and, for each edition, release tests/lint/assembly without the build cache, signs the APK, verifies its alignment, signature and certificate, and emits both APKs, SHA256SUMS, provenance.json and the filled F-Droid recipe under ignored build/release/VERSION/. That folder appears only when every step has passed, so a failed run can simply be repeated. A finished package is never overwritten. The script never uploads credentials or publishes anything.

Back up the original keystore and its password securely. Losing the signing key prevents compatible updates to existing installations. Old debug builds have another certificate; see [INSTALL.md](INSTALL.md) before changing installations.

## Updates inside the app

Installed apps whose owners allowed it read `releases/latest/download/provenance.json` once a day and offer that version if its versionCode is higher than their own. So:

- The release marked as latest must have the highest versionCode. Never mark a fix for an older line as latest.
- A published release reaches learners at once. There is no staged rollout.
- Keep the names of the APKs and of the keys in provenance.json. Keys may be added. Older apps read the file too.
- Versions before the updater cannot find a release. Their owners install the next one by hand.

## F-Droid

F-Droid builds the F-Droid edition from our tag and compares the result with `stylishsat-VERSION-fdroid.apk` from the release. If they match, it publishes our APK with our signature. The updater depends on this, because Android refuses an APK with another signature. The recipe says so with `Binaries` and `AllowedAPKSigningKeys`. Keep both from the first submission on.

The listing comes from [fastlane/metadata/android](../fastlane/metadata/android) in the tagged commit. The recipe template is [tools/release/fdroid/com.tomilov.stylishsat.yml](../tools/release/fdroid/com.tomilov.stylishsat.yml).

First submission, after a release that contains the F-Droid APK:

1. Check the [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) again. In December 2026 it asked for six months of public development. This repository has been public since 2026-09-07, so that is 2027-03-07.
2. Fork [fdroiddata](https://gitlab.com/fdroid/fdroiddata) on GitLab, create a branch and add `build/release/VERSION/com.tomilov.stylishsat.yml` as `metadata/com.tomilov.stylishsat.yml`.
3. Run `fdroid lint com.tomilov.stylishsat`, `fdroid rewritemeta com.tomilov.stylishsat` and `fdroid checkupdates --allow-dirty com.tomilov.stylishsat` there. Push the branch. The fork's pipeline builds the app and compares it with the release.
4. Open a merge request with the template for a new app. Say what reviewers will ask about: updates from GitHub are off until the user allows them, the edition has no local tutor because of LiteRT-LM, INTERNET is for that updater and the optional speech model, prompts for ChatGPT leave the app only when the user copies or shares them, SAT in the name is a trademark of the College Board and the listing says that it does not endorse the app, RECORD_AUDIO is for speaking practice, and the study material is a draft without expert review, as [its notices](../app/src/main/assets/licenses/content-notices.txt) explain.

Later versions need no request. F-Droid reads new `vX.Y.Z` tags and copies the last build entry of its recipe. When the JDK, SDK, NDK or CMake version changes, change the template and send the same change to fdroiddata, or its next build fails.

## CI and repository rules

CI builds without signing credentials, uses actions pinned by commit and validates tags against version.properties. The `CI` workflow can only read the repository. `CodeQL` can also write security events, and `Dependency submission` can write the dependency graph, which GitHub covers with the contents permission.

The `Protect main` ruleset requires the checks `Release build, tests and content` and the four `Analyze` jobs of CodeQL by name. Rename a job only together with the ruleset. `F-Droid edition` and `Device tests (Android 16 emulator)` are not required, so read their results before merging. Runs on main and tags are never cancelled by later pushes.

Gitleaks and actionlint are pinned by version and checksum in the CI workflow. Dependabot does not update them.
