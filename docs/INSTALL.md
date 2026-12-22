# Install StylishSAT

The latest APK includes Free Roam, SAT and IELTS Academic.

1. Open [the latest release](https://github.com/4wl2d/stylishSAT/releases/latest).
2. Download `stylishsat-VERSION.apk` to an Android 10+ ARM64 or x86_64 device.
3. Open the APK and allow installation from your browser/file manager when Android asks.
4. Choose your language, learning mode and daily minutes. You can change them later. An exam date is optional. If you have a backup file from another device, restore it on the first page.
5. Choose Free Roam to start a scene. For exam practice, start the diagnostic or browse lessons. Bundled practice, explanations and audio work without AI models.

The universal APK contains both architectures. The source ZIP is for developers and cannot be installed as an Android app. To build the app yourself, follow the [development guide](DEVELOPMENT.md).

## Optional local AI

Review model sources/terms in Settings, then download Gemma 4 E2B IT (~2.59 GB) and Whisper base.en (~148 MB). Downloads need internet and extra temporary storage. After installation, inference/transcription runs locally. Eligibility requires ARM64, the 8 GB RAM class and enough free memory; speed varies. First GPU preparation can take substantially longer than later runs. Models are optional and not included in the APK.

Speaking also supports manual transcripts. Microphone permission is needed only for recording. Text feedback does not assess pronunciation.

## Updates and existing drafts

Install a newer official release over the previous official release to retain data. Official releases use the same signing certificate and increasing versionCode.

Older local debug/draft APKs use another key and cannot be updated in place with an official release. Do not uninstall a draft containing data you need: uninstalling deletes progress, drafts, recordings and models, and 0.4.0 and earlier have no backup/export feature. Keep it and install the public release on another device or Android user profile.

From 0.5.0, use Settings → Your data to export an encrypted file. Keep the passphrase separately. Restore on a compatible app version at least as new as the one that made the backup. Models and interface settings are excluded. Free Roam records need 0.6.0 or later. If a backup uses a newer imported exam package, install the matching content from Settings in either exam mode before restoring. Keep the original package file with the backup. See [privacy](PRIVACY.md).

## Verify a download

Download SHA256SUMS beside the APK. Run `shasum -a 256 -c SHA256SUMS` on macOS or `sha256sum -c SHA256SUMS` on Linux.

SDK users can run `apksigner verify --verbose --print-certs stylishsat-VERSION.apk` and compare the certificate digest with the [official signing identity](RELEASE_VALIDATION.md#signing-identity).
