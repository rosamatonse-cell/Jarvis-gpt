# Android permissions and capability boundaries

| Capability | Android mechanism | User control / restriction |
|---|---|---|
| Contacts | Contacts Provider + runtime permission | Ask before create/edit/delete |
| Calls | ACTION_DIAL preferred; CALL_PHONE if enabled | Confirm before placing a call; call-log access is restricted |
| SMS | SMS intents; default SMS role for advanced inbox/send features | Confirm every send; SMS permissions are policy-restricted for Play distribution |
| Wi-Fi | Connectivity APIs + Settings Panel | Android 10+ blocks ordinary apps from directly toggling Wi-Fi |
| Bluetooth | BluetoothAdapter / system pairing UI | Runtime Nearby Devices permission on Android 12+; system UI for pairing |
| Camera | CameraX / Camera2 | Runtime camera permission; visible capture UI |
| Flashlight | CameraManager.setTorchMode | Camera hardware and permission/device support |
| Location | Fused/provider APIs | Runtime location permission; background access separately restricted |
| Apps | PackageManager + intents | Package visibility restrictions apply |
| Notifications | NotificationListenerService (separate user-granted access) | User enables access in Settings |
| Files | Storage Access Framework | User selects files/folders; avoid broad storage access |
| Volume | AudioManager | Respect audio focus and stream limits |
| Screenshots | MediaProjection | System consent dialog required |
| Screen automation | AccessibilityService | User must enable it in Android Settings; use only for user-directed actions |

## Safety policy
- Simple reversible actions can run after permissions are granted.
- Sending messages, deleting files, creating/editing contacts, sharing location, and placing calls require a clear confirmation step.
- Never bypass Android permission prompts or accessibility consent.
- Foreground microphone operation must have a persistent notification and a stop action.
- Never store API keys in the APK. Call the Render backend over HTTPS.
