# JARVIS MCP

A separate Node.js service that exposes JARVIS diagnostics to MCP-compatible clients and provides a secure bridge for the Android app.

## Render deployment

Create a **Web Service** from this repository:
- Root Directory: `mcp`
- Runtime: Node
- Build Command: `npm install`
- Start Command: `npm start`
- Health Check Path: `/health`

Set these environment variables in Render:
- `JARVIS_MCP_API_KEY`: generate a long random secret. Keep it private; do not put it in the APK or GitHub.
- `JARVIS_BRAIN_HEALTH_URL`: optional; defaults to `https://jarvis-ai-lfc.onrender.com/api/health`.
- `JARVIS_BRAIN_CHAT_URL`: optional; defaults to `https://jarvis-ai-lfc.onrender.com/api/chat`.
- `JARVIS_DEVICE_ID`: optional; defaults to `tecno-spark-8c`.

MCP endpoint: `https://YOUR-RENDER-SERVICE.onrender.com/mcp`
Health endpoint: `https://YOUR-RENDER-SERVICE.onrender.com/health`

The MCP client must send `Authorization: Bearer YOUR_JARVIS_MCP_API_KEY`. Do not share this key in screenshots or public messages.

## Initial MCP tools

- `jarvis_server_health` — MCP and online-brain reachability.
- `jarvis_test_brain` — sends a test prompt to the JARVIS chat endpoint.
- `jarvis_device_status` — latest report from the Android device.
- `jarvis_request_microphone_test` — queues a visible microphone-test request for the app.
- `jarvis_get_last_diagnostic` — reads the latest phone report.
- `jarvis_list_diagnostic_checks` — lists checks and their current integration requirements.

## Android bridge API

All device endpoints require the same Bearer key.

- `GET /api/device/pending-test?deviceId=tecno-spark-8c` — app polls for a requested test.
- `POST /api/device/report` — app submits JSON diagnostic results. Include `deviceId`.
- `GET /api/device/status?deviceId=tecno-spark-8c` — latest report.

Example report body:

```json
{
  "deviceId": "tecno-spark-8c",
  "appVersion": "debug",
  "androidVersion": "11",
  "checks": {
    "microphonePermission": "PASSOU",
    "microphoneCapture": "PASSOU",
    "voskRecognition": "PASSOU",
    "ttsPortuguese": "FALHOU",
    "internet": "PASSOU"
  },
  "details": {
    "recognizedTestPhrase": "teste de microfone"
  }
}
```

## Important limits and privacy

The MCP server cannot open the phone microphone remotely. It queues a request; the Android app must poll, show a clear prompt, obtain permission/user action, run the local test, and submit the result. Audio should remain on the phone; submit diagnostic status/transcription only, not microphone recordings.

The first server version keeps recent reports and pending requests in process memory. Render restarts/instance replacement can clear them; add persistent storage before relying on durable test queues. Never mark a phone test as passed until the Android app has actually performed it.


## Four-provider JARVIS AI Council

The MCP tool `jarvis_ai_council_debate` gives ChatGPT, Claude, Mistral and Grok the **same task and the same GitHub source snapshot**. It runs:
1. Independent first-round analysis by all four providers.
2. Cross-review: each successful provider receives the other first-round proposals and critiques them.
3. ChatGPT chair synthesis with consensus, disagreements, risks, files to change and tests to run.

The council is read-only: it does not write to GitHub or claim tests passed. Changes must be separately reviewed, committed to a development branch and tested.

### Render environment variables

Add these under the JARVIS MCP Render service. Enter the actual API keys in Render's secret environment-variable fields; never commit them to GitHub or put them in the Android APK.

- `JARVIS_COUNCIL_ACCESS_KEY` — a new long random secret used to authorize council runs.
- `OPENAI_API_KEY` — ChatGPT API key.
- `ANTHROPIC_API_KEY` — Claude API key.
- `MISTRAL_API_KEY` — Mistral API key.
- `XAI_API_KEY` — Grok API key.
- Optional model overrides: `OPENAI_MODEL`, `ANTHROPIC_MODEL`, `MISTRAL_MODEL`, `XAI_MODEL`.

Default model IDs are configured in `mcp/server.js`; override them if the model enabled for your API account differs. A council run stops before making provider calls if any of the four API keys is missing.

### Run the council

Call MCP tool `jarvis_ai_council_debate` with:
- `task`: the exact engineering task.
- `branch`: branch to inspect (defaults to `main`).
- `paths`: optional list of up to 40 exact repository file paths. If omitted, the server selects all safe text source, build, workflow and documentation files (up to 220,000 characters total).
- `accessKey`: the value of `JARVIS_COUNCIL_ACCESS_KEY`.

Sensitive paths such as `.env`, credentials, signing files, local properties and `gradle.properties` are blocked from context sharing. The council sends source code and the task to all four external AI providers, so do not include private customer data or secrets in the selected files. API usage may incur charges according to each provider's account and plan.
