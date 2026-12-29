# Third-party notices

StylishSAT code, documentation and project-authored materials are offered under [MIT](LICENSE), to the extent rights are held by the contributors. Third-party components retain their own licenses; the MIT grant does not override model terms or trademarks.

| Component | License / source |
| --- | --- |
| whisper.cpp / ggml, pinned commit 371b5a7561823ab2bb32142d2751e35e7534727b | [MIT notice](app/src/main/assets/licenses/whisper-LICENSE.txt), [source](https://github.com/ggml-org/whisper.cpp/tree/371b5a7561823ab2bb32142d2751e35e7534727b) |
| AndroidX, Jetpack Compose, Room, DataStore | [Apache-2.0](app/src/main/assets/licenses/Apache-2.0.txt), [AndroidX](https://android.googlesource.com/platform/frameworks/support/) |
| Protocol Buffers (part of DataStore) | [BSD-3-Clause](app/src/main/assets/licenses/protobuf-LICENSE.txt), [Google](https://github.com/protocolbuffers/protobuf) |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | Apache-2.0, [JetBrains](https://github.com/JetBrains/kotlin) |
| LiteRT-LM and LiteRT (not in the F-Droid edition) | Apache-2.0, [Google AI Edge](https://github.com/google-ai-edge/LiteRT-LM) |
| ListenableFuture, a single Guava interface (required by AndroidX) | Apache-2.0, [Google](https://github.com/google/guava) |
| Gson (required by LiteRT-LM, not in the F-Droid edition) | Apache-2.0, [Google](https://github.com/google/gson) |
| Okio (required by DataStore) | Apache-2.0, [Square](https://github.com/square/okio) |
| Gradle wrapper | Apache-2.0, [Gradle](https://github.com/gradle/gradle) |
| Piper TTS, piper-tts 1.8.0 (authoring tool; not bundled) | [GPL-3.0-or-later](https://github.com/OHF-voice/piper1-gpl); the exam audio and Free Roam voice notes use original project scripts |
| Piper voices Cori, John, Norman, Kristin, LJ Speech (used at authoring time; models not bundled) | [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices/tree/c10ece1aade47bb51c153c893d14e5bf8e5b7117) (MIT repository licence); model cards list public-domain training data (LibriVox, LJ Speech) |
| eSpeak NG 1.52.0 (authoring tool; executable not bundled) | [GPL-3.0-or-later](https://github.com/espeak-ng/espeak-ng/tree/1.52.0); audio for content packages up to 6, kept for earlier exercise versions |
| Gemma 4 E2B IT (optional separate download, not in the F-Droid edition) | [Apache-2.0](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/b3ca0d2f076785a8f4b2219ddbd2bdb99954eae1/README.md), [model source](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |
| Whisper base.en (optional separate download) | [MIT](https://github.com/openai/whisper/blob/main/LICENSE), [converted model source](https://huggingface.co/ggerganov/whisper.cpp) |

LiteRT-LM is under a free license, but the library that Google publishes also contains code whose source is not public. The F-Droid edition therefore leaves it out. Neither edition contains Google Play or Play services libraries.

No model weights are distributed in Git or the APK. The model catalog pins source revisions, sizes and checksums. Native/runtime dependencies can include additional transitive notices retained in their upstream distributions. The license texts above are also packaged in assets/licenses. See [content provenance](app/src/main/assets/licenses/content-notices.txt) and [content limitations](docs/CONTENT.md).
