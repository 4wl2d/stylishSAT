# Privacy

No account, advertising, analytics or automatic cloud sync. Responses, progress, drafts, recordings and models stay in app-private storage. System backup/device transfer are disabled for this data.

The app uses the internet for two things, and only if you ask for them: optional models and updates. Before a download it looks at the type of connection, only to ask you first when it is mobile data or limited Wi-Fi. Hugging Face and GitHub see the same name from every copy of the app, StylishSAT, instead of your phone model and Android version. Links open in your browser.

**Models.** When you tap Get, the app downloads a model from Hugging Face and checks its pinned size and SHA-256 hash. Hugging Face receives the usual details of a download, such as your IP address and the file requested. Local AI does not upload answers.

**Updates.** The app never looks for a new version until you allow it in Settings → App updates. After that:

- It reads one small file, provenance.json, from the latest release of this project on GitHub, once a day while the app is open and whenever you tap Check now. Without a connection it tries again later.
- It downloads the new APK only when you tap Install, checks its size and SHA-256 hash, and passes it to Android. Android asks you before installing and accepts only a file signed with the same key as the installed app. The permission to install packages serves nothing else.
- GitHub sees your IP address, the time and the file requested. Nothing about you, your answers or your installed version is sent.
- These files come straight from the developer. If you use F-Droid, they bypass the checks that F-Droid makes on the versions it publishes.

Turn the setting off to stop the checks and delete anything already downloaded. A copy signed with another key, such as a debug build, never checks at all.

Microphone access is optional. You can enter a transcript manually. Settings lists your recordings. You can save a copy of one to a place you choose, or delete it.

The optional daily reminder is scheduled on the device and is off by default. Notification permission is requested only when you switch it on, and the start-up permission only sets the reminder again after a restart. The app remembers the last day you studied so that it can stay quiet on that day. Nothing is sent anywhere.

Deliberately copying/sharing a ChatGPT prompt sends its previewed contents to your chosen destination under that service's policies.

Uninstalling or clearing storage deletes learning data/models. There is no account, cloud sync or automatic backup.

If Android reports that the study database is damaged, the app moves the damaged files to its private storage before it starts an empty database, and keeps only the newest copy. Records this version cannot read stay in the database, a copy of them is kept beside it, and encrypted exports include them.

## Encrypted export since 0.5.0

Settings → Your data → Export encrypted file writes one file to a location you choose with Android's file picker. It covers all learning modes. It contains every private record (answers, drafts, writing revisions, plans and course progress, the mistake notebook, exam sittings, feedback), the older content versions your answers refer to, and your Speaking recordings. Downloaded models and app settings are not included.

The file is encrypted on the device with AES-256-GCM, using a key derived from your passphrase with PBKDF2-HMAC-SHA256 (600,000 iterations, random salt). The passphrase is not stored and cannot be recovered; without it nobody, including you, can open the file. Every 64 KB block is authenticated, so a wrong passphrase, an edited file or a cut-off file is refused before anything is restored.

The file leaves the device only if you save or move it somewhere else. If you pick a cloud folder in the file picker, that provider stores the encrypted file under its own terms. An exported file is not deleted when you uninstall the app.

Restore (Settings → Your data → Restore, or the first page of a new installation) checks the whole file first, then adds what is missing. Saved answers on the device are never changed. For drafts, writing revisions, notebook entries and marks, the version edited later is kept. An empty goal, exam date or known result is filled in. A course from the backup replaces a local one only if it has finished days and the local one was never started. The answer open in a session always stays as it is. See [installation and updates](INSTALL.md) before switching builds. Versions up to 0.4.0 have no export.
