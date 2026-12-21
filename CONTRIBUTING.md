# Contributing

Bug reports, content corrections, ideas and focused pull requests are welcome. [Open an issue](https://github.com/4wl2d/stylishSAT/issues/new/choose) in English or Russian. Report security problems [privately](SECURITY.md). Before changing code, read the [development guide](docs/DEVELOPMENT.md) and [version policy](docs/VERSIONING.md).

For bugs, include the app version from Settings → About, the Android version, device model, study mode, reproduction steps and expected/actual behavior. Remove personal responses, recordings and identifiers from attachments. For content corrections, name the mode and section and quote the first words of the question, then add the disputed wording and supporting reasoning or a reliable reference.

The middle dot (U+00B7) is prohibited everywhere, including translations, exercises, test data, documentation, filenames and images. Do not encode it as an escape or entity. Use commas for lists and × for multiplication. Review screenshots by eye and run the repository checker before pushing. Keep versions and release notes out of both READMEs.

Run the [checks](docs/DEVELOPMENT.md#checks) before opening a pull request. Keep changes focused, explain the user-visible result and validation, preserve regression/migration fixtures, and update Unreleased in CHANGELOG.md. Do not include build output or models. Contributions use the repository's MIT license; retain third-party attribution.
