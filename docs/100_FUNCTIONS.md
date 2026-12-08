# JARVIS GPT — 100-function checklist

The canonical 100-function roadmap is in the repository README. This file tracks implementation state. All items begin as **planned**; no feature should be marked complete until tested on a physical Android device.

## Acceptance gates
- [ ] Voice activation works with screen off under Android foreground-service rules.
- [ ] Portuguese recognition and spoken response work offline using validated compact models.
- [ ] All commands have an explicit permission and capability check.
- [ ] Sensitive actions show a confirmation containing the exact target/action.
- [ ] User can cancel or say “Jarvis, parar”.
- [ ] App remains usable on a 3 GB RAM Android device without excessive background CPU use.
- [ ] No API secrets are bundled in the APK.
- [ ] Build and install verified on Android 11.
