# JARVIS GPT — Android Personal Assistant

Native Android assistant designed for hands-free voice interaction, offline speech, online reasoning through the owner's Render backend, and permission-aware device automation.

## Fixed product decisions
- One native Android APK; no companion apps.
- Wake phrase: **Jarvis**.
- No ElevenLabs dependency.
- Offline speech engine: Vosk Android with the official small Portuguese model bundled into the APK by CI and extracted once into the app's private storage.
- Online intelligence connects to the owner's Render backend. Never put API secrets in the APK.
- Optimize for Android 11 and low-memory devices (Tecno Spark 8C, 3 GB RAM).
- Simple reversible tasks may execute after permission is granted.
- Sending messages, deleting content, placing calls, and modifying personal data require explicit confirmation.
- Hands-free listening uses a visible foreground microphone service and persistent notification. No covert recording.

## Google Play permission-minimization decisions
- The initial build requests only Internet, microphone, camera (for flashlight control), foreground microphone service, notifications, and vibration.
- No SMS, call-log, contacts, broad storage, location, or notification-listener permissions are requested in the initial build.
- AccessibilityService is not declared in the initial manifest. It will only be added if a finished, user-directed core feature requires it and the Play policy declaration/disclosure can be satisfied.
- Microphone use is explained in the app before activation; Android displays a persistent foreground-service notification with an in-app stop control.
- Camera permission is used for the flashlight through Android CameraManager; if denied, voice features remain available.

## Hands-free voice implementation in this branch
- Native Android foreground service with a persistent notification while the microphone is active.
- Offline wake-word detection for **"Jarvis"** using Vosk; after activation, it captures a spoken command and stops after approximately 1.2 seconds of detected silence.
- Native Android Text-to-Speech speaks the response. Microphone capture is restarted only after speech playback completes, to reduce self-echo.
- The APK build bundles the official Portuguese small Vosk model (about 31 MB). On first activation, the app extracts it into private storage; the phone does not need to download the model. After extraction, wake-word detection and speech recognition run locally without sending microphone audio to a cloud service.
- Starter spoken commands: open WhatsApp/YouTube/Chrome, open Wi-Fi/Bluetooth/system/location settings, open camera, toggle flashlight where Android permissions allow, adjust media volume, open the dialer, and open an SMS draft. Calls and SMS are not sent automatically.
- The Vosk Portuguese small model is a compact mobile model, but its published benchmark indicates recognition limitations; real-world accuracy for Mozambican Portuguese must be tested on the target phone.
- Recognized text that is not a local device command is sent to the existing Render endpoint `https://jarvis-ai-lfc.onrender.com/api/chat`; only text is sent, never the raw microphone audio. The backend uses its configured Groq provider. The Android request allows a 30-second connection timeout and 60-second response timeout for Render cold starts.
- This implementation has not yet been tested on a physical Tecno Spark 8C. Background microphone operation is subject to Android foreground-service and battery-management rules.

## Android limitations
The app will use native Android APIs and runtime permissions. Android does not allow an ordinary app to silently grant permissions, bypass the lock screen, freely toggle every protected setting, or control all other apps without restrictions. Wi-Fi and Bluetooth changes may require Android system panels; SMS and call capabilities may require special default-app roles or distribution-policy review. Fully switching the phone off/on by voice is not available to ordinary third-party apps.

## 100-function roadmap
These are product goals, not claims that they are already implemented. Every feature requires API-level, permission, device and policy validation.

### 1. Conversation and reasoning
1. Natural Portuguese conversation. 2. Context-aware follow-ups. 3. Session memory. 4. User-approved preferences. 5. Task decomposition. 6. Multi-step planning. 7. Summarization. 8. Explain user-shared screen content. 9. General knowledge answers. 10. Online/offline mode selection.

### 2. Hands-free voice
11. Wake phrase “Jarvis”. 12. Offline Portuguese speech recognition (model validation required). 13. Offline spoken responses (model validation required). 14. Interrupt speech. 15. Repeat last answer. 16. Voice volume control. 17. Spoken confirmations. 18. Visible microphone foreground notification. 19. Push-to-talk fallback. 20. Audio-focus handling around calls and media.

### 3. Applications and navigation
21. Open installed apps. 22. Launch by spoken name. 23. Go home. 24. Open Android Settings. 25. Open supported app settings pages. 26. Show recent apps where supported. 27. Navigate back where supported. 28. Open a URL. 29. Search installed apps. 30. Start approved app workflows.

### 4. Screen and accessibility automation
31. Read accessible labels. 32. Identify exposed buttons and fields. 33. Tap a user-selected accessible element. 34. Enter text in focused fields. 35. Scroll. 36. Swipe. 37. Long-press. 38. Capture screen through an approved Android mechanism. 39. Describe UI when asked. 40. Stop automation immediately.

### 5. Contacts, calls and SMS
41. Search contacts with permission. 42. Read selected contact details. 43. Create contact after confirmation. 44. Edit contact after confirmation. 45. Prepare a call. 46. Place call after confirmation. 47. Open call history where permitted. 48. Prepare SMS draft. 49. Send SMS after confirmation and required role/permission. 50. Read selected SMS only where Android role and policy allow.

### 6. Connectivity and settings
51. Read Wi-Fi status. 52. Open Wi-Fi settings. 53. Request Wi-Fi connection through supported system UI. 54. Read Bluetooth state. 55. Open Bluetooth settings. 56. Pair through Android system UI. 57. Read battery level. 58. Read charging state. 59. Adjust media volume. 60. Open sound/display settings.

### 7. Camera, flashlight and location
61. Open camera. 62. Capture photo in-app after permission. 63. Record video only while visibly active. 64. Turn flashlight on where supported. 65. Turn flashlight off. 66. Read location after permission. 67. Share location after confirmation. 68. Navigate to a spoken destination. 69. Show location permission status. 70. Stop location updates on request.

### 8. Files and notifications
71. Browse user-selected files via Storage Access Framework. 72. Search granted file locations. 73. Open selected file. 74. Share file after confirmation. 75. Rename after confirmation. 76. Move where document APIs permit. 77. Delete only after confirmation. 78. Summarize notifications after Notification Listener permission. 79. Dismiss selected notification on request. 80. Open the originating app.

### 9. Productivity and automation
81. Create reminders. 82. Create alarms through supported APIs. 83. Start timer. 84. Create calendar event after confirmation. 85. Build reusable routines. 86. Run reversible routines. 87. Schedule visible routines. 88. Cancel routine. 89. Show task history. 90. Require confirmation for sensitive routine steps.

### 10. Security, privacy and reliability
91. Permission dashboard. 92. Explain permission purpose. 93. Per-action confirmation. 94. Confirmation timeout and cancel. 95. Emergency stop phrase. 96. Protected local settings storage. 97. Never expose backend secrets in APK. 98. Online/offline status. 99. Diagnostics and recovery. 100. Microphone/accessibility service status indicator.

## Build status
The native app scaffold and first offline hands-free voice cycle are committed. The latest main-branch Android build succeeded on 15 December 2026. Voice reliability updates are being validated on a separate repair branch; a successful CI build still does not replace physical-device tests.

## Security
Do not commit API keys, signing keys, personal data, or large speech-model binaries. Use environment secrets on the backend. Check licenses of every external library and model before distribution.
