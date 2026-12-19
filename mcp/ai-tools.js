import { z } from "zod";

const TASKS = {
  flux: {
    label: "FLUX — gerar imagens",
    model: "black-forest-labs/FLUX.1-schnell",
    input: "prompt",
    output: "image",
    note: "A geração depende de um Inference Provider compatível e da quota disponível."
  },
  instantir: {
    label: "InstantIR — restaurar fotografias",
    model: "InstantX/InstantIR",
    input: "image",
    output: "image",
    endpointRequired: true,
    note: "Modelo de restauração pesado; usar endpoint remoto."
  },
  photomate: {
    label: "Photo Mate — melhorar fotografias",
    model: "prithivMLmods/Photo-Mate-i2i",
    input: "image",
    output: "image",
    endpointRequired: true,
    note: "Space/modelo com interface própria; configurar JARVIS_AI_ENDPOINT_PHOTOMATE."
  },
  realesrgan: {
    label: "Real-ESRGAN — aumentar resolução",
    model: "xinntao/Real-ESRGAN",
    input: "image",
    output: "image",
    endpointRequired: true,
    note: "A disponibilidade depende do provider ou endpoint configurado."
  },
  midas: {
    label: "MiDaS Small — estimar profundidade",
    model: "litert-community/MiDaS-small",
    input: "image",
    output: "image",
    endpointRequired: true,
    note: "A versão LiteRT destina-se a execução local; esta integração remota requer endpoint compatível."
  },
  movenet: {
    label: "MoveNet INT8 — reconhecer poses humanas",
    model: "STMicroelectronics/movenet",
    input: "image",
    output: "json",
    endpointRequired: true,
    note: "O modelo INT8 é destinado a runtime móvel; para execução remota configure um endpoint compatível."
  },
  mobilesam: {
    label: "MobileSAM — segmentar imagens",
    model: "qualcomm/MobileSam",
    input: "image",
    output: "image",
    endpointRequired: true,
    note: "A execução local exige os ficheiros encoder/decoder ONNX ou TFLite; remoto requer provider compatível."
  },
  nllb: {
    label: "NLLB-200 — traduzir idiomas",
    model: "facebook/nllb-200-distilled-600M",
    input: "text",
    output: "json",
    note: "Licença CC-BY-NC 4.0: não utilizar comercialmente sem autorização/licença adequada."
  },
  blip: {
    label: "BLIP — descrever imagens",
    model: "Salesforce/blip-image-captioning-base",
    input: "image",
    output: "json",
    note: "Gera uma descrição textual da imagem."
  },
  phi4: {
    label: "Phi-4 Multimodal — analisar imagens e documentos",
    model: "microsoft/Phi-4-multimodal-instruct",
    input: "image_and_text",
    output: "json",
    endpointRequired: true,
    note: "Modelo grande; requer endpoint remoto multimodal compatível."
  },
  outpaint: {
    label: "Image Outpaint — expandir fotografias",
    model: "fffiloni/diffusers-image-outpaint",
    input: "image",
    output: "image",
    endpointRequired: true,
    note: "Space com API própria; configurar JARVIS_AI_ENDPOINT_OUTPAINT."
  }
};

const MAX_IMAGE_CHARS = 8 * 1024 * 1024;

function cleanBase64(value) {
  if (typeof value !== "string") throw new Error("A imagem deve ser enviada em base64.");
  const stripped = value.replace(/^data:image\\/[a-zA-Z0-9.+-]+;base64,/, "").replace(/\\s/g, "");
  if (!stripped || stripped.length > MAX_IMAGE_CHARS) {
    throw new Error("Imagem vazia ou demasiado grande. Limite aproximado: 6 MB.");
  }
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(stripped)) throw new Error("Formato base64 inválido.");
  return stripped;
}

async function requestInference(task, payload) {
  const config = TASKS[task];
  const endpointEnv = "JARVIS_AI_ENDPOINT_" + task.toUpperCase();
  const endpoint = process.env[endpointEnv];
  if (config.endpointRequired && !endpoint) {
    throw new Error("Esta função precisa de um endpoint próprio. Configura " + endpointEnv + " no Render.");
  }
  const token = process.env.HF_TOKEN || "";
  if (!endpoint && !token) {
    throw new Error("HF_TOKEN não está configurado no Render. Cria um token Hugging Face com permissão de Inference Providers e adiciona-o como variável secreta HF_TOKEN.");
  }
  const url = endpoint || ("https://router.huggingface.co/hf-inference/models/" + config.model);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 90000);
  try {
    const response = await fetch(url, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "accept": "application/json, image/*",
        ...(token ? { authorization: "Bearer " + token } : {})
      },
      body: JSON.stringify(payload),
      signal: controller.signal
    });
    const buffer = Buffer.from(await response.arrayBuffer());
    const contentType = response.headers.get("content-type") || "";
    if (!response.ok) {
      const body = buffer.toString("utf8").slice(0, 1200);
      throw new Error("Provider " + response.status + ": " + body);
    }
    if (contentType.startsWith("image/")) {
      return {
        content: [
          { type: "text", text: JSON.stringify({ task, status: "success", model: config.model, contentType }) },
          { type: "image", data: buffer.toString("base64"), mimeType: contentType.split(";")[0] }
        ]
      };
    }
    const raw = buffer.toString("utf8");
    let result;
    try { result = JSON.parse(raw); } catch { result = { output: raw.slice(0, 12000) }; }
    return {
      content: [{ type: "text", text: JSON.stringify({ task, status: "success", model: config.model, result }, null, 2) }]
    };
  } finally {
    clearTimeout(timer);
  }
}

export function registerJarvisAiTools(server) {
  server.registerTool("jarvis_ai_catalog", {
    title: "JARVIS AI capabilities",
    description: "Lists the 11 AI image, vision and language capabilities and their model/runtime requirements.",
    inputSchema: {}
  }, async () => ({
    content: [{ type: "text", text: JSON.stringify(Object.entries(TASKS).map(([id, task]) => ({
      id, ...task,
      execution: task.endpointRequired ? "requires dedicated endpoint" : "Hugging Face Inference Providers or configured endpoint",
      ready: task.endpointRequired ? Boolean(process.env["JARVIS_AI_ENDPOINT_" + id.toUpperCase()]) : Boolean(process.env.HF_TOKEN || process.env["JARVIS_AI_ENDPOINT_" + id.toUpperCase()])
    })), null, 2) }]
  }));

  server.registerTool("jarvis_ai_run", {
    title: "Run a JARVIS AI capability",
    description: "Runs one of the 11 registered AI tasks through Hugging Face Inference Providers or a private endpoint configured in Render. Send images as base64 without a data URL prefix. Some tasks require their own endpoint; availability and free quota depend on the provider.",
    inputSchema: {
      task: z.enum(Object.keys(TASKS)),
      prompt: z.string().max(3000).optional(),
      text: z.string().max(6000).optional(),
      imageBase64: z.string().max(MAX_IMAGE_CHARS).optional(),
      sourceLanguage: z.string().max(12).optional(),
      targetLanguage: z.string().max(12).optional()
    }
  }, async ({ task, prompt, text, imageBase64, sourceLanguage, targetLanguage }) => {
    const config = TASKS[task];
    let payload;
    if (config.input === "prompt") {
      if (!prompt?.trim()) throw new Error("Escreve uma descrição para gerar a imagem.");
      payload = { inputs: prompt.trim() };
    } else if (config.input === "text") {
      if (!text?.trim()) throw new Error("Escreve o texto que queres traduzir.");
      if (!sourceLanguage || !targetLanguage) throw new Error("Indica sourceLanguage e targetLanguage (códigos NLLB, por exemplo por_Latn e eng_Latn).");
      payload = { inputs: text.trim(), parameters: { src_lang: sourceLanguage, tgt_lang: targetLanguage } };
    } else {
      if (!imageBase64) throw new Error("Seleciona uma imagem e envia-a em imageBase64.");
      const image = cleanBase64(imageBase64);
      if (config.input === "image_and_text") {
        if (!prompt?.trim()) throw new Error("Escreve uma pergunta sobre a imagem/documento.");
        payload = { inputs: { image, prompt: prompt.trim() } };
      } else if (task === "instantir" || task === "photomate") {
        payload = { inputs: image, parameters: { prompt: prompt || "Restore and enhance this photograph naturally." } };
      } else if (task === "outpaint") {
        payload = { inputs: image, parameters: { prompt: prompt || "Expand the image naturally beyond its borders." } };
      } else {
        payload = { inputs: image };
      }
    }
    try {
      return await requestInference(task, payload);
    } catch (error) {
      return { isError: true, content: [{ type: "text", text: JSON.stringify({
        task, status: "unavailable", message: error.message,
        model: config.model,
        hint: "Verifica HF_TOKEN, a quota do provider e o endpoint específico desta tarefa."
      }, null, 2) }] };
    }
  });
}
