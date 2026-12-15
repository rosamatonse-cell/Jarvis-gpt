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


// Scoped GitHub integration. The token is server-side only and is never returned.
const GITHUB_TOKEN = process.env.JARVIS_MCP_GITHUB_TOKEN || "";
const GITHUB_REPOSITORY = process.env.JARVIS_GITHUB_REPOSITORY || "rosamatonse-cell/Jarvis-gpt";
const GITHUB_WRITE_KEY = process.env.JARVIS_MCP_GITHUB_WRITE_KEY || "";
const GH_API = "https://api.github.com";
function assertWriteAccess(input) {
  if (!GITHUB_TOKEN) throw new Error("GitHub write access is not configured: add JARVIS_MCP_GITHUB_TOKEN to Render.");
  if (!GITHUB_WRITE_KEY || input.writeKey !== GITHUB_WRITE_KEY) throw new Error("Write denied: valid private writeKey required.");
}
function ghPath(path) { return path.split("/").map(encodeURIComponent).join("/"); }
async function githubRequest(path, options = {}) {
  if (path.startsWith("/search/code") && !GITHUB_TOKEN) {
    throw new Error("GitHub code search requires JARVIS_MCP_GITHUB_TOKEN; ordinary public-repository reads do not.");
  }
  const response = await fetch(GH_API + path, {
    ...options,
    headers: {
      accept: "application/vnd.github+json",
      ...(GITHUB_TOKEN ? { authorization: "Bearer " + GITHUB_TOKEN } : {}),
      "x-github-api-version": "2022-11-28",
      ...(options.body ? { "content-type": "application/json" } : {}),
      ...(options.headers || {})
    }
  });
  const raw = await response.text();
  let data;
  try { data = raw ? JSON.parse(raw) : {}; } catch { data = { raw: raw.slice(0, 30000) }; }
  if (!response.ok) throw new Error("GitHub API " + response.status + ": " + (data.message || raw.slice(0, 500)));
  return data;
}
function ghText(value) { return JSON.stringify(value, null, 2); }
function ghRef(branch) { return branch.split("/").map(encodeURIComponent).join("/"); }



// Four-provider AI council. API credentials and the council access key stay on Render.
const COUNCIL_ACCESS_KEY = process.env.JARVIS_COUNCIL_ACCESS_KEY || "";
const COUNCIL_PROVIDERS = [
  { id: "chatgpt", label: "ChatGPT", key: process.env.OPENAI_API_KEY, model: process.env.OPENAI_MODEL || "gpt-4.1-mini" },
  { id: "claude", label: "Claude", key: process.env.ANTHROPIC_API_KEY, model: process.env.ANTHROPIC_MODEL || "claude-sonnet-4-5" },
  { id: "mistral", label: "Mistral", key: process.env.MISTRAL_API_KEY, model: process.env.MISTRAL_MODEL || "mistral-small-latest" },
  { id: "grok", label: "Grok", key: process.env.XAI_API_KEY, model: process.env.XAI_MODEL || "grok-3-mini" }
];
function assertCouncilAccess(input) {
  if (!COUNCIL_ACCESS_KEY) throw new Error("Conselho ainda não configurado: falta JARVIS_COUNCIL_ACCESS_KEY no Render.");
  if (input.accessKey !== COUNCIL_ACCESS_KEY) throw new Error("Acesso ao Conselho negado: accessKey inválida.");
  const missing = COUNCIL_PROVIDERS.filter(p => !p.key).map(p => p.id);
  if (missing.length) throw new Error("Faltam chaves API no Render para: " + missing.join(", ") + ". Nenhuma discussão foi iniciada.");
}
async function councilFetch(url, options = {}) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 90000);
  try {
    const response = await fetch(url, { ...options, signal: controller.signal });
    const raw = await response.text();
    let data;
    try { data = raw ? JSON.parse(raw) : {}; } catch { data = { raw: raw.slice(0, 1500) }; }
    if (!response.ok) throw new Error("HTTP " + response.status + ": " + (data.error?.message || data.message || raw.slice(0, 500)));
    return data;
  } finally { clearTimeout(timer); }
}
async function callCouncilProvider(provider, messages) {
  if (provider.id === "claude") {
    const data = await councilFetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: { "content-type": "application/json", "x-api-key": provider.key, "anthropic-version": "2023-06-01" },
      body: JSON.stringify({ model: provider.model, max_tokens: 1800, messages: messages.filter(m => m.role !== "system"), system: messages.find(m => m.role === "system")?.content || "" })
    });
    return (data.content || []).filter(x => x.type === "text").map(x => x.text).join("\n");
  }
  const endpoint = provider.id === "chatgpt" ? "https://api.openai.com/v1/chat/completions"
    : provider.id === "mistral" ? "https://api.mistral.ai/v1/chat/completions"
    : "https://api.x.ai/v1/chat/completions";
  const data = await councilFetch(endpoint, {
    method: "POST",
    headers: { "content-type": "application/json", authorization: "Bearer " + provider.key },
    body: JSON.stringify({ model: provider.model, messages, temperature: 0.2, max_tokens: 1800 })
  });
  return data.choices?.[0]?.message?.content || JSON.stringify(data).slice(0, 5000);
}
async function loadCouncilRepositoryContext(branch, requestedPaths) {
  const prefix = "/repos/" + GITHUB_REPOSITORY;
  let paths = requestedPaths;
  if (!paths.length) {
    const tree = await githubRequest(prefix + "/git/trees/" + encodeURIComponent(branch) + "?recursive=1");
    const candidates = (tree.tree || []).filter(item => item.type === "blob" &&
      /\.(kt|kts|java|xml|js|mjs|json|md|yml|yaml|gradle)$/i.test(item.path) &&
      !/(^|\/)(\.env|local\.properties|secrets?|credentials?|keystore|signing)(\/|\.|$)/i.test(item.path) &&
      !/gradle\.properties$/i.test(item.path));
    const priority = p => p === "README.md" ? 0 : p === "mcp/server.js" ? 1 :
      /app\/src\/main\/.*\.(kt|java|xml)$/i.test(p) ? 2 : /build\.gradle\.kts$/.test(p) ? 3 : 4;
    paths = candidates.sort((a,b) => priority(a.path)-priority(b.path)).map(x => x.path);
  }
  if (paths.length > 40) throw new Error("Limite de 40 ficheiros de código/documentação por debate.");
  const files = [];
  let totalChars = 0;
  for (const path of paths) {
    if (/(^|\/)(\.env|local\.properties|secrets?|credentials?|keystore|signing)(\/|\.|$)/i.test(path) || /gradle\.properties$/i.test(path)) {
      throw new Error("Ficheiro sensível bloqueado no contexto do conselho: " + path);
    }
    const d = await githubRequest(prefix + "/contents/" + ghPath(path) + "?ref=" + encodeURIComponent(branch));
    if (Array.isArray(d) || d.type !== "file") throw new Error("Não é um ficheiro: " + path);
    const content = d.encoding === "base64" ? Buffer.from(d.content, "base64").toString("utf8") : d.content;
    const clipped = content.slice(0, 50000);
    totalChars += clipped.length;
    if (totalChars > 220000) throw new Error("Contexto do repositório excede 220 mil caracteres. Divide a tarefa por módulos.");
    files.push({ path, sha: d.sha, content: clipped, truncated: clipped.length < content.length });
  }
  if (!files.length) throw new Error("Não foram encontrados ficheiros de código para partilhar.");
  return files;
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


  const gh = (name, title, description, inputSchema, handler) =>
    server.registerTool(name, { title, description, inputSchema }, handler);

  gh("jarvis_satellite_catalog", "List Copernicus satellite collections",
    "Lists satellite and Earth-observation collections available in the public Copernicus STAC catalogue.",
    { limit: z.number().int().min(1).max(100).default(50) },
    async ({ limit }) => {
      const result = await fetchJson(COPERNICUS_STAC + "/collections?limit=" + limit, { timeout: 20000 });
      if (!result.ok) throw new Error("Copernicus STAC returned HTTP " + result.status);
      const collections = (result.data.collections || []).map((item) => ({
        id: item.id, title: item.title, description: item.description
      }));
      return { content: [{ type: "text", text: ghText({
        source: "Copernicus Data Space Ecosystem",
        catalogue: COPERNICUS_STAC,
        count: collections.length,
        collections
      }) }] };
    });

  gh("jarvis_satellite_search", "Search satellite imagery",
    "Searches Copernicus STAC for Sentinel-2 optical or Sentinel-1 radar scenes by bounding box and date range. Returns scene metadata and asset links, not live video.",
    {
      collection: z.enum(["sentinel-2-l2a", "sentinel-1-grd"]).default("sentinel-2-l2a"),
      bbox: z.array(z.number()).length(4).describe("West, south, east, north longitude/latitude bounding box."),
      startDate: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
      endDate: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
      maxCloudCover: z.number().min(0).max(100).default(30),
      limit: z.number().int().min(1).max(20).default(5)
    },
    async ({ collection, bbox, startDate, endDate, maxCloudCover, limit }) => {
      if (bbox[0] >= bbox[2] || bbox[1] >= bbox[3] || bbox[0] < -180 || bbox[2] > 180 || bbox[1] < -90 || bbox[3] > 90) {
        throw new Error("Invalid bbox. Use [west, south, east, north] in longitude/latitude.");
      }
      if (startDate > endDate) throw new Error("startDate must be on or before endDate.");
      const body = {
        collections: [collection],
        bbox,
        datetime: startDate + "T00:00:00Z/" + endDate + "T23:59:59Z",
        limit,
        sortby: [{ field: "datetime", direction: "desc" }]
      };
      if (collection === "sentinel-2-l2a") {
        body.query = { "eo:cloud_cover": { lte: maxCloudCover } };
      }
      const result = await fetchJson(COPERNICUS_STAC + "/search", {
        method: "POST",
        timeout: 30000,
        headers: { "content-type": "application/json", "accept": "application/geo+json, application/json" },
        body: JSON.stringify(body)
      });
      if (!result.ok) throw new Error("Copernicus STAC search failed with HTTP " + result.status + ": " + JSON.stringify(result.data).slice(0, 1200));
      const features = (result.data.features || []).map((feature) => ({
        id: feature.id,
        collection: feature.collection,
        datetime: feature.properties?.datetime,
        cloudCover: feature.properties?.["eo:cloud_cover"] ?? null,
        platform: feature.properties?.platform ?? null,
        bbox: feature.bbox,
        assets: Object.fromEntries(Object.entries(feature.assets || {}).map(([key, asset]) => [key, {
          title: asset.title ?? null,
          type: asset.type ?? null,
          href: asset.href
        }]))
      }));
      return { content: [{ type: "text", text: ghText({
        status: "SEARCH_COMPLETED",
        source: "Copernicus Data Space Ecosystem STAC",
        collection,
        bbox,
        dateRange: { start: startDate, end: endDate },
        resultCount: features.length,
        next: result.data.links?.some((link) => link.rel === "next") || false,
        scenes: features
      }) }] };
    });

  gh("jarvis_github_repo_info", "JARVIS repository information", "Reads metadata for the configured JARVIS GitHub repository.", {},
    async () => { const d = await githubRequest("/repos/" + GITHUB_REPOSITORY); return { content: [{ type: "text", text: ghText({ name:d.full_name, private:d.private, defaultBranch:d.default_branch, url:d.html_url, updatedAt:d.updated_at, permissions:d.permissions }) }] }; });

  gh("jarvis_github_list_branches", "List JARVIS branches", "Lists branches and latest commit SHAs.", { perPage:z.number().int().min(1).max(100).default(30) },
    async ({perPage}) => { const d = await githubRequest("/repos/" + GITHUB_REPOSITORY + "/branches?per_page=" + perPage); return { content:[{type:"text",text:ghText(d.map(x=>({name:x.name,sha:x.commit.sha,protected:x.protected}))) }] }; });

  gh("jarvis_github_read_file", "Read JARVIS source file", "Reads a UTF-8 source file and returns its content and blob SHA.", { path:z.string().min(1).max(500), branch:z.string().default("main") },
    async ({path,branch}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/contents/"+ghPath(path)+"?ref="+encodeURIComponent(branch)); if(Array.isArray(d)||d.type!=="file") throw new Error("Path is not a single file."); const content=d.encoding==="base64"?Buffer.from(d.content,"base64").toString("utf8"):d.content; return {content:[{type:"text",text:ghText({path:d.path,sha:d.sha,size:d.size,url:d.html_url,content})}]}; });

  gh("jarvis_github_search_code", "Search JARVIS code", "Searches indexed source code in the configured repository.", { query:z.string().min(1).max(200), perPage:z.number().int().min(1).max(30).default(10) },
    async ({query,perPage}) => { const d=await githubRequest("/search/code?q="+encodeURIComponent(query+" repo:"+GITHUB_REPOSITORY)+"&per_page="+perPage); return {content:[{type:"text",text:ghText({total:d.total_count,items:(d.items||[]).map(x=>({path:x.path,url:x.html_url,sha:x.sha}))})}]}; });

  gh("jarvis_github_get_commit", "Get JARVIS commit", "Reads commit metadata and changed-file summaries.", { sha:z.string().min(7).max(64) },
    async ({sha}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/commits/"+encodeURIComponent(sha)); return {content:[{type:"text",text:ghText({sha:d.sha,message:d.commit?.message,author:d.commit?.author,url:d.html_url,files:(d.files||[]).map(f=>({path:f.filename,status:f.status,additions:f.additions,deletions:f.deletions,patch:f.patch}))})}]}; });

  gh("jarvis_github_compare_commits", "Compare JARVIS commits", "Compares branches or commits and lists changed files.", { base:z.string().min(1), head:z.string().min(1) },
    async ({base,head}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/compare/"+encodeURIComponent(base)+"..."+encodeURIComponent(head)); return {content:[{type:"text",text:ghText({status:d.status,aheadBy:d.ahead_by,behindBy:d.behind_by,commits:d.total_commits,files:(d.files||[]).map(f=>({path:f.filename,status:f.status,additions:f.additions,deletions:f.deletions}))})}]}; });

  gh("jarvis_github_list_workflows", "List JARVIS workflows", "Lists GitHub Actions workflows for Android builds and checks.", {},
    async () => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/actions/workflows?per_page=100"); return {content:[{type:"text",text:ghText((d.workflows||[]).map(w=>({id:w.id,name:w.name,path:w.path,state:w.state,url:w.html_url}))) }]}; });

  gh("jarvis_github_list_workflow_runs", "List JARVIS workflow runs", "Lists recent CI and APK build runs.", { perPage:z.number().int().min(1).max(50).default(10), branch:z.string().optional() },
    async ({perPage,branch}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/actions/runs?per_page="+perPage+(branch?"&branch="+encodeURIComponent(branch):"")); return {content:[{type:"text",text:ghText((d.workflow_runs||[]).map(r=>({id:r.id,name:r.name,status:r.status,conclusion:r.conclusion,branch:r.head_branch,sha:r.head_sha,url:r.html_url,createdAt:r.created_at}))) }]}; });

  gh("jarvis_github_get_workflow_run", "Get JARVIS workflow run", "Checks the state and result of one GitHub Actions run.", { runId:z.number().int().positive() },
    async ({runId}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/actions/runs/"+runId); return {content:[{type:"text",text:ghText({id:d.id,name:d.name,status:d.status,conclusion:d.conclusion,branch:d.head_branch,sha:d.head_sha,url:d.html_url,createdAt:d.created_at,updatedAt:d.updated_at})}]}; });

  gh("jarvis_github_list_pull_requests", "List JARVIS pull requests", "Lists pull requests for code review.", { state:z.enum(["open","closed","all"]).default("open"), perPage:z.number().int().min(1).max(50).default(20) },
    async ({state,perPage}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/pulls?state="+state+"&per_page="+perPage); return {content:[{type:"text",text:ghText(d.map(p=>({number:p.number,title:p.title,state:p.state,draft:p.draft,head:p.head.ref,base:p.base.ref,url:p.html_url}))) }]}; });

  gh("jarvis_github_get_pull_request", "Get JARVIS pull request", "Reads pull request details and mergeability.", { pullNumber:z.number().int().positive() },
    async ({pullNumber}) => { const p=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/pulls/"+pullNumber); return {content:[{type:"text",text:ghText({number:p.number,title:p.title,body:p.body,state:p.state,draft:p.draft,merged:p.merged,mergeable:p.mergeable,head:p.head?.ref,base:p.base?.ref,url:p.html_url})}]}; });

  gh("jarvis_github_get_pull_request_diff", "Review JARVIS pull request diff", "Fetches the textual diff of a pull request for code review.", { pullNumber:z.number().int().positive() },
    async ({pullNumber}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/pulls/"+pullNumber,{headers:{accept:"application/vnd.github.diff"}}); return {content:[{type:"text",text:typeof d==="string"?d.slice(0,30000):ghText(d)}]}; });

  gh("jarvis_github_list_pull_request_files", "List JARVIS pull request files", "Lists changed files and line counts in a pull request.", { pullNumber:z.number().int().positive() },
    async ({pullNumber}) => { const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/pulls/"+pullNumber+"/files?per_page=100"); return {content:[{type:"text",text:ghText(d.map(f=>({path:f.filename,status:f.status,additions:f.additions,deletions:f.deletions,changes:f.changes,url:f.blob_url}))) }]}; });

  gh("jarvis_github_create_branch", "Create JARVIS development branch", "Creates a development branch. Requires private writeKey.", { branchName:z.string().min(3).max(100), baseBranch:z.string().default("main"), writeKey:z.string().min(1) },
    async ({branchName,baseBranch,writeKey}) => { assertWriteAccess({writeKey}); const b=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/ref/heads/"+ghRef(baseBranch)); const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/refs",{method:"POST",body:JSON.stringify({ref:"refs/heads/"+branchName,sha:b.object.sha})}); return {content:[{type:"text",text:ghText({created:true,branch:branchName,sha:d.object.sha})}]}; });

  gh("jarvis_github_create_file", "Create JARVIS source file", "Creates a UTF-8 file on a branch. Requires private writeKey.", { path:z.string().min(1), content:z.string(), branch:z.string().default("main"), message:z.string().min(5), writeKey:z.string().min(1) },
    async ({path,content,branch,message,writeKey}) => { assertWriteAccess({writeKey}); const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/contents/"+ghPath(path),{method:"PUT",body:JSON.stringify({message,content:Buffer.from(content,"utf8").toString("base64"),branch})}); return {content:[{type:"text",text:ghText({created:true,path,commit:d.commit?.sha,url:d.content?.html_url})}]}; });

  gh("jarvis_github_update_file", "Update JARVIS source file", "Replaces a file using its current blob SHA. Requires private writeKey.", { path:z.string().min(1), content:z.string(), sha:z.string().min(20), branch:z.string().default("main"), message:z.string().min(5), writeKey:z.string().min(1) },
    async ({path,content,sha,branch,message,writeKey}) => { assertWriteAccess({writeKey}); const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/contents/"+ghPath(path),{method:"PUT",body:JSON.stringify({message,content:Buffer.from(content,"utf8").toString("base64"),sha,branch})}); return {content:[{type:"text",text:ghText({updated:true,path,commit:d.commit?.sha,blobSha:d.content?.sha,url:d.content?.html_url})}]}; });

  gh("jarvis_github_delete_file", "Delete JARVIS source file", "Deletes a file using its current blob SHA. Requires private writeKey.", { path:z.string().min(1), sha:z.string().min(20), branch:z.string().default("main"), message:z.string().min(5), writeKey:z.string().min(1) },
    async ({path,sha,branch,message,writeKey}) => { assertWriteAccess({writeKey}); const d=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/contents/"+ghPath(path),{method:"DELETE",body:JSON.stringify({message,sha,branch})}); return {content:[{type:"text",text:ghText({deleted:true,path,commit:d.commit?.sha})}]}; });

  gh("jarvis_github_create_pull_request", "Open JARVIS code review pull request", "Opens a pull request for a development branch. Requires private writeKey.", { title:z.string().min(5), body:z.string().default(""), head:z.string().min(1), base:z.string().default("main"), draft:z.boolean().default(true), writeKey:z.string().min(1) },
    async ({title,body,head,base,draft,writeKey}) => { assertWriteAccess({writeKey}); const p=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/pulls",{method:"POST",body:JSON.stringify({title,body,head,base,draft})}); return {content:[{type:"text",text:ghText({created:true,number:p.number,url:p.html_url,state:p.state,draft:p.draft})}]}; });

  gh("jarvis_github_update_pull_request", "Update JARVIS pull request", "Updates PR title, description or state; does not merge. Requires private writeKey.", { pullNumber:z.number().int().positive(), title:z.string().optional(), body:z.string().optional(), state:z.enum(["open","closed"]).optional(), writeKey:z.string().min(1) },
    async ({pullNumber,title,body,state,writeKey}) => { assertWriteAccess({writeKey}); const p=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/pulls/"+pullNumber,{method:"PATCH",body:JSON.stringify({title,body,state})}); return {content:[{type:"text",text:ghText({updated:true,number:p.number,title:p.title,state:p.state,url:p.html_url})}]}; });

  gh("jarvis_github_create_issue", "Create JARVIS development issue", "Creates a tracked bug or improvement issue. Requires private writeKey.", { title:z.string().min(5), body:z.string().default(""), writeKey:z.string().min(1) },
    async ({title,body,writeKey}) => { assertWriteAccess({writeKey}); const i=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/issues",{method:"POST",body:JSON.stringify({title,body})}); return {content:[{type:"text",text:ghText({created:true,number:i.number,url:i.html_url})}]}; });

  gh("jarvis_github_add_issue_comment", "Comment on JARVIS issue", "Adds a progress or audit comment to an issue. Requires private writeKey.", { issueNumber:z.number().int().positive(), body:z.string().min(1).max(6000), writeKey:z.string().min(1) },
    async ({issueNumber,body,writeKey}) => { assertWriteAccess({writeKey}); const c=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/issues/"+issueNumber+"/comments",{method:"POST",body:JSON.stringify({body})}); return {content:[{type:"text",text:ghText({created:true,id:c.id,url:c.html_url})}]}; });

  gh("jarvis_github_create_release", "Create JARVIS GitHub release", "Creates a draft or published tagged release. Requires private writeKey.", { tagName:z.string().min(1), name:z.string().min(1), body:z.string().default(""), target:z.string().default("main"), draft:z.boolean().default(true), prerelease:z.boolean().default(false), writeKey:z.string().min(1) },
    async ({tagName,name,body,target,draft,prerelease,writeKey}) => { assertWriteAccess({writeKey}); const r=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/releases",{method:"POST",body:JSON.stringify({tag_name:tagName,name,body,target_commitish:target,draft,prerelease})}); return {content:[{type:"text",text:ghText({created:true,id:r.id,tag:r.tag_name,url:r.html_url,draft:r.draft})}]}; });

  gh("jarvis_github_trigger_workflow", "Run JARVIS GitHub Actions workflow", "Dispatches a workflow on a branch; dispatch acceptance does not mean build success. Requires private writeKey.", { workflowFile:z.string().min(1), branch:z.string().default("main"), writeKey:z.string().min(1) },
    async ({workflowFile,branch,writeKey}) => { assertWriteAccess({writeKey}); await githubRequest("/repos/"+GITHUB_REPOSITORY+"/actions/workflows/"+encodeURIComponent(workflowFile)+"/dispatches",{method:"POST",body:JSON.stringify({ref:branch})}); return {content:[{type:"text",text:ghText({dispatched:true,workflowFile,branch,note:"Check workflow runs for the actual result."})}]}; });

  gh("jarvis_github_apply_code_changes", "Apply reviewed JARVIS code changes", "Creates one atomic commit containing up to 20 complete file replacements on an existing development branch. Requires private writeKey. Review the diff and run tests before merging.", {
    branch:z.string().default("feature/jarvis-update"), message:z.string().min(5),
    files:z.array(z.object({path:z.string().min(1),content:z.string()})).min(1).max(20),
    writeKey:z.string().min(1)
  }, async ({branch,message,files,writeKey}) => {
    assertWriteAccess({writeKey});
    const ref=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/ref/heads/"+ghRef(branch));
    const parentSha=ref.object.sha;
    const parent=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/commits/"+parentSha);
    const entries=await Promise.all(files.map(async f=>{
      const b=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/blobs",{method:"POST",body:JSON.stringify({content:f.content,encoding:"utf-8"})});
      return {path:f.path,mode:"100644",type:"blob",sha:b.sha};
    }));
    const tree=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/trees",{method:"POST",body:JSON.stringify({base_tree:parent.tree.sha,tree:entries})});
    const commit=await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/commits",{method:"POST",body:JSON.stringify({message,tree:tree.sha,parents:[parentSha]})});
    await githubRequest("/repos/"+GITHUB_REPOSITORY+"/git/refs/heads/"+ghRef(branch),{method:"PATCH",body:JSON.stringify({sha:commit.sha,force:false})});
    return {content:[{type:"text",text:ghText({committed:true,branch,commit:commit.sha,files:files.map(f=>f.path),note:"Atomic commit created; review branch diff and run tests before merging."})}]};
  });


  gh("jarvis_ai_council_debate", "Run the JARVIS four-AI council",
    "All four configured models receive the same task and the same GitHub source snapshot. They answer independently, then review one another's proposals, and ChatGPT produces a final synthesis. This tool never writes to GitHub. API keys remain on Render; use the private council access key.",
    {
      task: z.string().min(10).max(5000),
      branch: z.string().min(1).max(100).default("main"),
      paths: z.array(z.string().min(1).max(300)).max(8).default([]),
      accessKey: z.string().min(1)
    },
    async ({ task, branch, paths, accessKey }) => {
      assertCouncilAccess({ accessKey });
      const started = Date.now();
      const files = await loadCouncilRepositoryContext(branch, paths);
      const sourceSnapshot = files.map(f => "### FILE: " + f.path + " (blob " + f.sha + ")" + (f.truncated ? " [TRUNCATED]" : "") + "\n" + f.content).join("\n\n");
      const system = "És membro de um conselho de engenharia de software. Trabalha no mesmo repositório JARVIS que os outros especialistas. Sê concreto: cita caminhos e funções existentes, separa factos de hipóteses, identifica riscos, testes necessários e não inventes testes executados. Nunca peças nem exponhas segredos.";
      const shared = "REPOSITÓRIO: " + GITHUB_REPOSITORY + "\nBRANCH/SNAPSHOT: " + branch + "\nTAREFA COMUM:\n" + task + "\n\nCÓDIGO PARTILHADO COM TODAS AS IAs:\n" + sourceSnapshot;
      const firstRound = await Promise.all(COUNCIL_PROVIDERS.map(async provider => {
        try {
          const answer = await callCouncilProvider(provider, [
            { role: "system", content: system },
            { role: "user", content: shared + "\n\nRONDA 1: analisa independentemente e propõe a melhor solução. Ainda não alteres o repositório." }
          ]);
          return { id: provider.id, name: provider.label, model: provider.model, status: "OK", answer: answer.slice(0, 7000) };
        } catch (error) {
          return { id: provider.id, name: provider.label, model: provider.model, status: "FALHOU", error: error.message };
        }
      }));
      const successful = firstRound.filter(x => x.status === "OK");
      if (successful.length < 2) {
        return { content: [{ type: "text", text: ghText({ status: "COUNCIL_INCOMPLETE", successful: successful.length, required: 2, firstRound, note: "Não houve respostas suficientes para um debate entre IAs. Nenhuma alteração foi feita no GitHub." }) }] };
      }
      const debate = successful.map(x => "### " + x.name + " (" + x.model + ")\n" + x.answer).join("\n\n");
      const reviewMessages = [
        { role: "system", content: system + " Nesta ronda, deves ler as propostas dos outros membros e apontar concordâncias, erros, contradições e a melhor síntese. Não concordes por cortesia." },
        { role: "user", content: shared + "\n\nPROPOSTAS DA PRIMEIRA RONDA:\n" + debate + "\n\nRONDA 2: faz revisão cruzada das propostas acima. Indica o que manter, rejeitar ou verificar." }
      ];
      const secondRound = await Promise.all(successful.map(async provider => {
        try {
          const answer = await callCouncilProvider(provider, reviewMessages);
          return { id: provider.id, name: provider.label, model: provider.model, status: "OK", review: answer.slice(0, 5000) };
        } catch (error) {
          return { id: provider.id, name: provider.label, model: provider.model, status: "FALHOU", error: error.message };
        }
      }));
      const reviewText = secondRound.filter(x => x.status === "OK").map(x => "### " + x.name + "\n" + x.review).join("\n\n");
      let finalDecision;
      try {
        finalDecision = await callCouncilProvider(COUNCIL_PROVIDERS[0], [
          { role: "system", content: "És o presidente do Conselho JARVIS. Não escondas discordâncias. Produz decisão técnica baseada apenas no código e argumentos fornecidos. Distingue decisão, pontos não resolvidos e testes pendentes. Não afirmes que código foi alterado." },
          { role: "user", content: shared + "\n\nPROPOSTAS INICIAIS:\n" + debate + "\n\nREVISÕES CRUZADAS:\n" + reviewText + "\n\nDECISÃO FINAL: apresenta recomendação, consenso, divergências, riscos, ficheiros a alterar e plano de testes. Não escrevas código final nem alteres GitHub nesta fase." }
        ]);
      } catch (error) {
        finalDecision = "Síntese automática do presidente falhou: " + error.message + "\nConsultar as respostas e revisões individuais acima.";
      }
      return { content: [{ type: "text", text: ghText({
        status: "DEBATE_CONCLUÍDO",
        repository: GITHUB_REPOSITORY,
        branch,
        sourceFiles: files.map(f => ({ path: f.path, sha: f.sha, truncated: f.truncated })),
        participating: successful.map(x => x.name),
        firstRound,
        crossReviews: secondRound,
        finalDecision,
        elapsedMs: Date.now() - started,
        githubChangesMade: false,
        nextStep: "Rever a decisão e, só depois, preparar uma alteração numa branch e executar testes."
      }) }] };
    });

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
