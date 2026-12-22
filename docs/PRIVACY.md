# Privacy

No account, advertising, analytics or automatic cloud sync. Responses, progress, drafts, recordings and models stay in app-private storage. System backup/device transfer are disabled for this data.

Internet permission supports optional model downloads from configured Hugging Face sources. Providers receive normal download-request metadata. The app validates pinned sizes and SHA-256 hashes. Local AI does not upload answers. Before a download the app looks at the type of connection, only to ask you first when it is mobile data or limited Wi-Fi. Links in Settings → About open in your browser.

Microphone access is optional. You can enter a transcript manually. Settings lists your recordings. You can save a copy of one to a place you choose, or delete it.

The optional daily reminder is scheduled on the device and is off by default. Notification permission is requested only when you switch it on, and the start-up permission only sets the reminder again after a restart. The app remembers the last day with an answer so that it can stay quiet on that day. Nothing is sent anywhere.

Deliberately copying/sharing a ChatGPT prompt sends its previewed contents to your chosen destination under that service's policies.

Uninstalling or clearing storage deletes learning data/models. There is no account, cloud sync or automatic backup.

If Android reports that the study database is damaged, the app moves the damaged files to its private storage before it starts an empty database, and keeps only the newest copy. Records this version cannot read stay in the database, a copy of them is kept beside it, and encrypted exports include them.

## Encrypted export since 0.5.0

Settings → Your data → Export encrypted file writes one file to a location you choose with Android's file picker. It covers all learning modes. It contains every private record (answers, drafts, writing revisions, plans and course progress, the mistake notebook, exam sittings, feedback), the older content versions your answers refer to, and your Speaking recordings. Downloaded models and app settings are not included.

The file is encrypted on the device with AES-256-GCM, using a key derived from your passphrase with PBKDF2-HMAC-SHA256 (600,000 iterations, random salt). The passphrase is not stored and cannot be recovered; without it nobody, including you, can open the file. Every 64 KB block is authenticated, so a wrong passphrase, an edited file or a cut-off file is refused before anything is restored.

The file leaves the device only if you save or move it somewhere else. If you pick a cloud folder in the file picker, that provider stores the encrypted file under its own terms. An exported file is not deleted when you uninstall the app.

Restore (Settings → Your data → Restore, or the first page of a new installation) checks the whole file first, then adds what is missing. Saved answers on the device are never changed. For drafts, writing revisions, notebook entries and marks, the version edited later is kept. An empty goal, exam date or known result is filled in. A course from the backup replaces a local one only if it has finished days and the local one was never started. The answer open in a session always stays as it is. See [installation and updates](INSTALL.md) before switching builds. Versions up to 0.4.0 have no export.
