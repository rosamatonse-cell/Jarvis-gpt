# JARVIS — Whisper Tiny INT8 integration

## Status

- Work branch: `feature/whisper-tiny-int8`
- Existing Vosk service inspected; Vosk currently performs both wake-word detection and full command transcription.
- No production recognition code has been switched yet. Keep `main` unchanged until the Android build and device tests pass.

## Intended runtime

1. Keep Vosk's small Portuguese grammar running for the wake phrase ("Jarvis").
2. After wake detection, capture a bounded mono audio segment at 16 kHz.
3. Run Whisper Tiny INT8 locally on that segment and return Portuguese text.
4. Pass the text to the existing `DeviceCommandRouter`; preserve the Render brain as online fallback.
5. Keep Android TextToSpeech unchanged.

Whisper is not the always-on wake-word detector. Running it continuously would waste CPU and battery.

## Model/runtime compatibility finding

The selected Hugging Face repository provides two related INT8 artifacts:

- `whisper_tiny_30s_i8.litertlm` (~41.8 MB): packaged for LiteRT-LM Omni's C++ `OmniEngine` / `omni_runner`.
- `whisper_tiny_30s_i8.tflite` (~41.1 MB): standalone encoder model intended for the LiteRT Android ASR pipeline.

The LiteRT-LM Kotlin chat API is not an audio transcription API. For this Android app, the more direct documented route is the standalone INT8 `.tflite` artifact with the Google LiteRT speech-recognition Android sample's pipeline: audio preprocessing, encoder/decoder, tokenizer, and postprocessing. Do not point the LiteRT-LM Kotlin chat Engine at the Whisper audio bundle.

## Android constraints

- Current JARVIS: minSdk 26, Android 11 target device, Java/Kotlin 17, ARM ABIs arm64-v8a and armeabi-v7a.
- The Google ASR sample currently declares minSdk 31 and uses a native Hugging Face tokenizer library. Compatibility with Android 11/API 30 must be checked before adopting its implementation.
- Prefer CPU inference first; do not assume NPU support on the target phone.
- Download the model and tokenizer into app-private storage with size/checksum validation and clear progress/error status. Do not silently make the APK 42 MB larger.
- Once downloaded, transcription must work without Internet. First-time download requires a connection unless the model is preloaded into the APK.

## Required implementation work

- Port the minimal Whisper-specific LiteRT ASR classes and native tokenizer support from Google's official `google-ai-edge/litert-samples` speech-recognition Android sample, retaining Apache-2.0 notices.
- Add a model configuration for Whisper Tiny INT8: 30-second input window, 400-point FFT, 80 mel bins, 3,000 frames, Whisper log-mel normalization, Whisper tokenizer, encoder/decoder signatures.
- Force Portuguese transcription by providing the correct Whisper decoder prefix (language/task tokens); do not rely on the model's English default.
- Add a `WhisperCommandRecognizer` adapter and route only post-wake command audio through it. Keep Vosk as a fallback if model download or inference fails.
- Add unit tests for audio conversion, Portuguese decoder prefix, empty/long audio, and recognizer failure fallback.
- Build the debug APK and test on Android 11 / Tecno Spark 8C before making Whisper the default command recognizer.

## Acceptance criteria

- Wake phrase still works with no network.
- Spoken Portuguese commands are transcribed locally after first model installation.
- Existing local device commands, online brain fallback, history, and TTS continue to work.
- If Whisper cannot initialize, JARVIS reports the issue and safely falls back to Vosk rather than becoming silent.
- No changes are merged into `main` until CI build and physical-device tests pass.

## Reference implementations

- Google LiteRT ASR Android sample: https://github.com/google-ai-edge/litert-samples/tree/main/samples/litert/speech_recognition
- Whisper Tiny INT8 model: https://huggingface.co/litert-community/whisper-tiny
- LiteRT-LM Omni Whisper documentation: https://github.com/google-ai-edge/LiteRT-LM/blob/main/omni/docs/whisper-tiny.README.md
