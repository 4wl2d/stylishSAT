# Install StylishSAT

The latest APK includes Free Roam, SAT and IELTS Academic.

1. Open [the latest release](https://github.com/4wl2d/stylishSAT/releases/latest).
2. Download `stylishsat-VERSION.apk` to an Android 10+ ARM64 or x86_64 device.
3. Open the APK and allow installation from your browser/file manager when Android asks.
4. Choose your language, learning mode and daily minutes. You can change them later. An exam date is optional. If you have a backup file from another device, restore it on the first page.
5. Choose Free Roam to start a scene. For exam practice, start the diagnostic or browse lessons. Bundled practice, explanations and audio work without AI models.

The universal APK contains both architectures. Releases after 0.7.0 also contain `stylishsat-VERSION-fdroid.apk`, the F-Droid edition. It has no local AI feedback, because the library for it is published without all of its source code. Everything else, including local transcription, is the same. Both editions have the same signature, so you can install one over the other and keep your data. The source ZIP cannot be installed as an Android app, and it lacks the code of whisper.cpp. To build the app yourself, clone the repository as the [development guide](DEVELOPMENT.md) describes.

## Optional local AI

Local feedback with Gemma is only in the main APK. Transcription with Whisper is in both editions.

Read the sources and terms under Settings → About → Licenses, then download Gemma 4 E2B IT (~2.59 GB) and Whisper base.en (~148 MB). Downloads need internet and extra temporary storage. After installation, inference/transcription runs locally. Eligibility requires ARM64, the 8 GB RAM class and enough free memory; speed varies. First GPU preparation can take substantially longer than later runs. Models are optional and not included in the APK.

Speaking also supports manual transcripts. Microphone permission is needed only for recording. Text feedback does not assess pronunciation.

## Updates and existing drafts

Install a newer official release over the previous official release to retain data. Official releases use the same signing certificate and increasing versionCode.

You can do this from the app. Allow it once in Settings → App updates, and a banner at the top of Settings appears when a new version is out. Tap Install there. The first time, Android asks you to allow installs from StylishSAT. The app closes during the installation, then you can open it again. See [privacy](PRIVACY.md) for what this sends. Versions up to 0.7 do not have this feature.

The app always updates to its own edition. If you also use the F-Droid app, it can offer its edition over the main APK from GitHub, because both have the same signature. Your data would stay, but local AI feedback would be gone. To keep it, decline that update in F-Droid.

Older local debug/draft APKs use another key and cannot be updated in place with an official release. Do not uninstall a draft containing data you need: uninstalling deletes progress, drafts, recordings and models, and 0.4.0 and earlier have no backup/export feature. Keep it and install the public release on another device or Android user profile.

From 0.5.0, use Settings → Your data to export an encrypted file. Keep the passphrase separately. Restore on a compatible app version at least as new as the one that made the backup. Models and interface settings are excluded. Free Roam records need 0.6.0 or later. If a backup uses a newer imported exam package, install the matching content from Settings in either exam mode before restoring. Keep the original package file with the backup. See [privacy](PRIVACY.md).

## Verify a download

Download SHA256SUMS beside the APK. Run `shasum -a 256 --ignore-missing -c SHA256SUMS` on macOS or `sha256sum --ignore-missing -c SHA256SUMS` on Linux. The file lists every APK of the release, and the command checks the ones you have: the name of yours must be followed by OK.

SDK users can run `apksigner verify --verbose --print-certs stylishsat-VERSION.apk` and compare the certificate digest with the [official signing identity](RELEASE_VALIDATION.md#signing-identity).
