import http from "node:http";
import { randomUUID } from "node:crypto";
import { URL } from "node:url";
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { z } from "zod";

const PORT = Number(process.env.PORT || 3000);
const API_KEY = process.env.JARVIS_MCP_API_KEY || "";
const BRAIN_HEALTH_URL = process.env.JARVIS_BRAIN_HEALTH_URL || "https://jarvis-ai-lfc.onrender.com/api/health";
const BRAIN_CHAT_URL = process.env.JARVIS_BRAIN_CHAT_URL || "https://jarvis-ai-lfc.onrender.com/api/chat";
const DEVICE_ID = process.env.JARVIS_DEVICE_ID || "tecno-spark-8c";
const MAX_REPORTS = 100;
const reports = [];
const pendingTests = new Map();

function authorized(req) {
  if (!API_KEY) return false;
  const header = req.headers.authorization || "";
  return header === `Bearer ${API_KEY}`;
}
function send(res, status, data) {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" });
  res.end(JSON.stringify(data));
}
async function readJson(req) {
  let raw = "";
  for await (const chunk of req) {
    raw += chunk;
    if (raw.length > 1_000_000) throw new Error("Request body too large");
  }
  return raw ? JSON.parse(raw) : {};
}
async function fetchJson(url, options = {}) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), options.timeout || 12000);
  try {
    const response = await fetch(url, { ...options, signal: controller.signal });
    const text = await response.text();
    let data;
    try { data = JSON.parse(text); } catch { data = { raw: text.slice(0, 1000) }; }
    return { ok: response.ok, status: response.status, data };
  } finally {
    clearTimeout(timer);
  }
}
function latestReport(deviceId) {
  return [...reports].reverse().find((r) => r.deviceId === deviceId) || null;
}

function makeMcpServer() {
  const server = new McpServer({ name: "jarvis-gpt", version: "1.0.0" });

  server.registerTool("jarvis_server_health", {
    title: "JARVIS server health",
    description: "Checks the MCP service and the configured JARVIS brain health endpoint. Does not claim to test the phone microphone.",
    inputSchema: {}
  }, async () => {
    try {
      const brain = await fetchJson(BRAIN_HEALTH_URL);
      return { content: [{ type: "text", text: JSON.stringify({
        mcp: "online",
        brain: brain.ok ? "reachable" : "http_error",
        brainHttpStatus: brain.status,
        brainResponse: brain.data,
        deviceLastSeen: latestReport(DEVICE_ID)?.receivedAt || null
      }, null, 2) }] };
    } catch (error) {
      return { content: [{ type: "text", text: JSON.stringify({
        mcp: "online", brain: "unreachable", error: error.message,
        note: "The phone and its microphone have not been tested by this server."
      }, null, 2) }] };
    }
  });

  server.registerTool("jarvis_test_brain", {
    title: "Test JARVIS brain",
    description: "Sends a harmless test message to the configured JARVIS chat API and reports HTTP status, response and latency.",
    inputSchema: { message: z.string().min(1).max(1000).default("Responde apenas: teste do cérebro JARVIS concluído.") }
  }, async ({ message }) => {
    const started = Date.now();
    try {
      const result = await fetchJson(BRAIN_CHAT_URL, {
        method: "POST", timeout: 65000,
        headers: { "content-type": "application/json", "accept": "application/json" },
        body: JSON.stringify({ message, history: [] })
      });
      return { content: [{ type: "text", text: JSON.stringify({
        status: result.ok ? "PASSOU" : "FALHOU",
        httpStatus: result.status, latencyMs: Date.now() - started,
        reply: result.data?.reply ?? result.data
      }, null, 2) }] };
    } catch (error) {
      return { content: [{ type: "text", text: JSON.stringify({
        status: "FALHOU", latencyMs: Date.now() - started, error: error.message
      }, null, 2) }] };
    }
  });

  server.registerTool("jarvis_device_status", {
    title: "JARVIS Android device status",
    description: "Returns the latest diagnostics reported by the JARVIS Android app. If no report exists, status is NOT TESTADO.",
    inputSchema: { deviceId: z.string().min(1).max(100).default(DEVICE_ID) }
  }, async ({ deviceId }) => {
    const report = latestReport(deviceId);
    return { content: [{ type: "text", text: JSON.stringify(report ? {
      status: "REPORT_RECEIVED", report
    } : {
      status: "NOT TESTADO",
      deviceId,
      explanation: "The Android app has not submitted a device diagnostic report yet."
    }, null, 2) }] };
  });

  server.registerTool("jarvis_request_microphone_test", {
    title: "Request Android microphone test",
    description: "Queues a microphone diagnostic request for the Android app. The app must receive it, show a visible prompt and obtain user action/permission before recording. This tool cannot directly access the phone microphone.",
    inputSchema: { deviceId: z.string().min(1).max(100).default(DEVICE_ID) }
  }, async ({ deviceId }) => {
    const testId = randomUUID();
    const test = { testId, type: "microphone", status: "waiting_for_app", createdAt: new Date().toISOString() };
    pendingTests.set(deviceId, test);
    return { content: [{ type: "text", text: JSON.stringify({
      status: "REQUEST_QUEUED",
      deviceId, ...test,
      next: "The Android app must poll /api/device/pending-test, display a visible prompt, and submit measured results. No audio is captured by the MCP server."
    }, null, 2) }] };
  });

  server.registerTool("jarvis_get_last_diagnostic", {
    title: "Get latest JARVIS diagnostic report",
    description: "Reads the most recent Android diagnostic report including microphone, Vosk, TTS, permissions, network and app version when supplied by the app.",
    inputSchema: { deviceId: z.string().min(1).max(100).default(DEVICE_ID) }
  }, async ({ deviceId }) => {
    const report = latestReport(deviceId);
    return { content: [{ type: "text", text: JSON.stringify(report || {
      status: "NOT TESTADO", deviceId, message: "No Android diagnostic report has been received."
    }, null, 2) }] };
  });

  server.registerTool("jarvis_list_diagnostic_checks", {
    title: "List JARVIS diagnostic checks",
    description: "Lists the diagnostic areas supported by the JARVIS phone bridge and clearly marks checks that require an Android app report.",
    inputSchema: {}
  }, async () => ({ content: [{ type: "text", text: JSON.stringify([
    { check: "MCP server", method: "server health", availability: "server-side" },
    { check: "Online brain", method: "test chat endpoint", availability: "server-side" },
    { check: "Internet on phone", method: "Android connectivity report", availability: "requires app integration" },
    { check: "Microphone permission and capture", method: "visible on-device microphone test", availability: "requires app integration and user action" },
    { check: "Vosk recognition", method: "transcription test on device", availability: "requires app integration and user action" },
    { check: "Portuguese TTS", method: "speak test phrase and report engine result", availability: "requires app integration and user action" },
    { check: "Battery, Android version, memory", method: "Android system diagnostics", availability: "requires app integration" },
    { check: "Device commands", method: "permission-aware command self-tests", availability: "requires app integration; sensitive actions need confirmation" }
  ], null, 2) }] }));

  return server;
}

const httpServer = http.createServer(async (req, res) => {
  const url = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);

  if (req.method === "GET" && url.pathname === "/health") {
    return send(res, 200, { service: "jarvis-mcp", status: "online", mcpEndpoint: "/mcp", authenticated: Boolean(API_KEY) });
  }

  if (url.pathname === "/mcp") {
    // ChatGPT custom connectors configured as "No authentication" cannot send
    // this server's private Bearer key. Keep the MCP tools read/test-only and
    // require the Bearer key for every Android device bridge endpoint below.
    if (req.method !== "POST" && req.method !== "GET" && req.method !== "DELETE") {
      return send(res, 405, { error: "Method not allowed" });
    }
    const mcp = makeMcpServer();
    const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: undefined });
    res.on("close", () => { transport.close(); mcp.close(); });
    try {
      await mcp.connect(transport);
      const body = req.method === "POST" ? await readJson(req) : undefined;
      await transport.handleRequest(req, res, body);
    } catch (error) {
      if (!res.headersSent) send(res, 500, { error: error.message });
    }
    return;
  }

  if (url.pathname.startsWith("/api/device/")) {
    if (!authorized(req)) return send(res, 401, { error: "Unauthorized" });

    if (req.method === "GET" && url.pathname === "/api/device/pending-test") {
      const deviceId = url.searchParams.get("deviceId") || DEVICE_ID;
      const test = pendingTests.get(deviceId) || null;
      if (test) pendingTests.delete(deviceId);
      return send(res, 200, { test });
    }

    if (req.method === "POST" && url.pathname === "/api/device/report") {
      try {
        const body = await readJson(req);
        if (!body.deviceId || typeof body.deviceId !== "string") return send(res, 400, { error: "deviceId is required" });
        const report = {
          ...body,
          receivedAt: new Date().toISOString(),
          deviceId: body.deviceId,
          reportId: randomUUID()
        };
        reports.push(report);
        while (reports.length > MAX_REPORTS) reports.shift();
        return send(res, 201, { accepted: true, reportId: report.reportId, receivedAt: report.receivedAt });
      } catch (error) {
        return send(res, 400, { error: error.message });
      }
    }

    if (req.method === "GET" && url.pathname === "/api/device/status") {
      const deviceId = url.searchParams.get("deviceId") || DEVICE_ID;
      return send(res, 200, { report: latestReport(deviceId) });
    }
  }

  return send(res, 404, { error: "Not found" });
});

httpServer.listen(PORT, "0.0.0.0", () => {
  console.log(`JARVIS MCP listening on port ${PORT}`);
  if (!API_KEY) console.warn("JARVIS_MCP_API_KEY is missing: MCP and device endpoints are locked.");
});
