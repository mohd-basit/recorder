# Recorder

A voice recorder that writes transcripts on the phone with whisper.cpp: 30+ languages, optional English translation, search inside transcripts. Audio never leaves the phone.

Native Android app written in Java, no third-party UI libraries. Minimum Android 8 (Gallery and Recorder: Android 11); targets Android 16.

## Build
```bash
./gradlew assembleRelease   # or: gradle assembleRelease (Gradle 8.11, JDK 17)
```

Without your own signing key the build uses Android's debug key.

## whisper.cpp
Transcription uses [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT), included as a git submodule. Clone with:

```bash
git clone --recurse-submodules https://github.com/mohd-basit/recorder.git
```

The speech model (57 MB or 190 MB) is downloaded inside the app on first use.

## Languages
The app follows the phone's language: English, Hindi, Urdu, Bengali, Marathi, Tamil, Telugu, Gujarati, Punjabi, Arabic, Spanish, Portuguese, French, German, Indonesian, Russian, Turkish, Japanese, Korean, Chinese (Simplified) and Vietnamese, with right-to-left layouts for Arabic and Urdu. Corrections from native speakers are welcome: the text lives in `res/values-<language>/strings.xml`.

## Licence
Apache License 2.0, see [LICENSE](LICENSE).
