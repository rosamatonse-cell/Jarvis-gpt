# Voice stack integration

This document records the source projects reviewed for JARVIS and the integration boundaries.

## Current change: optional HayaiTTS engine selection

JARVIS now detects the Android TTS service package `dev.ahmedmohamed.hayaitts` and prefers it when installed. If HayaiTTS fails to initialize or has no Portuguese voice installed, JARVIS retries the phone's default Android TTS engine once. Speech recognition remains independent and continues to use the existing bundled Portuguese Vosk model.

HayaiTTS is a separate Android system TTS engine, not an embedded library in this Apache-2.0 application. The user must install the engine and one Portuguese voice package in its own catalog for this path to be used. Portuguese entries observed in the HayaiTTS model catalog include Piper Cadu (pt-BR) and Dii (pt-PT); their model sizes differ, so choose a small Piper voice first on low-memory devices.

## Reviewed upstream projects

| Project | Reusable engineering idea | Integration decision |
|---|---|---|
| [HayaiTTS](https://github.com/HayaiApp/HayaiTTS) | Android TextToSpeech engine backed by sherpa-onnx; offline voices | Optional system TTS provider detected by JARVIS. Do not embed its GPL-3.0 application/runtime into this Apache-2.0 app without a deliberate relicensing decision. |
| [Jude Julius Jarvis](https://github.com/judejulius/jarvis) | Offline wake-word detection, streaming STT, Kokoro/cloud voice fallback, continuous conversation and accessibility task execution | Architecture reference only. GPL-3.0; do not copy source files into this Apache-2.0 app. |
| [Jarvis-Libre](https://github.com/lee-b/Jarvis-Libre) | Persistent microphone capture, VAD, one-exchange-at-a-time state machine, playback off main thread, echo/feedback prevention | Architecture reference for future refactoring. GPL-3.0; no source copied. |
| [TakeoutFM Assistant](https://github.com/takeoutfm/takeout_assistant) | Vosk offline recognition, wake phrase followed by command routing, Android intents | Behavioral reference. Its Flutter application is not a drop-in Android/Kotlin module; no source copied. |

## Required verification

- [ ] CI compiles the JARVIS branch.
- [ ] Unit tests cover TTS engine selection and fallback policy.
- [ ] On an Android device with HayaiTTS and a Portuguese voice installed, JARVIS speaks a fixed Portuguese test phrase.
- [ ] Without HayaiTTS, JARVIS falls back to the device's default TTS engine.
- [ ] With HayaiTTS installed but no Portuguese voice, JARVIS falls back instead of remaining silent.
- [ ] After speech finishes, the microphone listening loop resumes without capturing JARVIS's own audio.
- [ ] Physical-device tests confirm audio output routing, volume, Bluetooth/headset behavior and screen-off operation.

A successful Gradle build does not prove microphone or speaker hardware works. Those checks must be reported separately.
