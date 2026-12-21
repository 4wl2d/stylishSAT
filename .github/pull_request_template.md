## Change

What was wrong or missing, and what a learner or contributor will notice now.

## Validation

- [ ] `python3 tools/release/check_repository.py` and `python3 -m unittest discover -s tools/release/tests`
- [ ] `python3 tools/content/validate_bank.py --report build/content-validation.json`
- [ ] `./gradlew :app:testReleaseUnitTest :app:lintRelease :storage:lintRelease`
- [ ] A line under Unreleased in CHANGELOG.md, if users will notice the change

List anything else you checked, with the device or emulator, and what you could not check.

<!--
UI: add screenshots in English and Russian, without personal data.
Content or saved data: explain the new versions or the migration and the test that covers it.
-->
