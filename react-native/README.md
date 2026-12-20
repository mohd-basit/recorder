# Recorder (React Native)

The React Native rebuild of Recorder. The Java app on `main` stays as it is.

Recorder makes voice recordings and writes transcripts on the phone with [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT): 30+ languages, optional English translation, and search inside transcripts. Audio never leaves the phone. Only the speech model is downloaded once, from Hugging Face.

## How it's split

| Path | What it is |
|---|---|
| `App.tsx`, `src/` | Every screen: the list and record panel, one recording, transcript settings |
| `modules/recorder-native/` | Android only: the Java app's recording and transcribing services, model download and whisper.cpp bridge (`cpp/transcribe.c`), plus a small Kotlin bridge to the screens |
| `src/i18n/*.json` | The words in 21 languages, made from `../res/values*/strings.xml` by `scripts/strings-to-json.py` |
| `design-system/` | The private design system, as a git submodule |

The Android side keeps the Java app's storage. Recordings go to the phone's Recordings folder, transcripts stay private to the app, and settings carry over. Upgrading from the Java app keeps everything.

whisper.cpp is built from `../third_party/whisper.cpp` (the submodule on `main`). If that folder is empty, it's built from `tools/whisper.cpp` next to the `repos` folder. Only 64-bit ARM is built, as in the Java app.

## iPhone

Not ready yet. iPhone shows a "coming" screen. It needs its own recorder (allowed in the background for a recorder app) and an iOS build of whisper.cpp. The screens are already shared.

## Build

```bash
git submodule update --init design-system
npm install
ANDROID_HOME=~/Library/Android/sdk npx expo run:android --variant release
```

## Licence

Apache License 2.0, see [LICENSE](../LICENSE).
