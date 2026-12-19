package com.jarvisgpt.android

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.util.Base64
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * JARVIS AI Studio. Remote Gradio tools are called only after the user selects an image
 * and explicitly starts a task. No provider secrets are stored in the APK.
 */
class JarvisAiStudioActivity : AppCompatActivity() {
    private val io = Executors.newSingleThreadExecutor()
    private var selectedImage: Uri? = null
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var prompt: EditText
    private lateinit var output: TextView
    private lateinit var runButton: Button

    private data class Tool(val title: String, val description: String, val space: String?, val api: String?, val kind: String)
    private val tools = listOf(
        Tool("FLUX — Gerar imagens", "Criação de imagens a partir de texto.", "evalstate-flux1-schnell.hf.space", "flux1_schnell_infer", "generate"),
        Tool("InstantIR — Restaurar fotografias", "Restauração remota de fotografias.", "fffiloni-instantir.hf.space", "InstantIR_instantir_restore", "image"),
        Tool("Photo Mate — Melhorar fotografias", "Melhoramento e edição de fotografias.", "prithivmlmods-photo-mate-i2i.hf.space", "Photo_Mate_i2i_infer", "image"),
        Tool("Real-ESRGAN — Aumentar imagens", "Aumento de resolução. Endpoint Real-ESRGAN ainda não validado.", null, null, "pending"),
        Tool("MiDaS Small — Estimar profundidade", "Mapa de profundidade. Modelo Android ainda não integrado.", null, null, "pending"),
        Tool("MoveNet INT8 — Reconhecer movimentos", "Estimativa de pose a partir da câmara. Modelo TFLite ainda não integrado.", null, null, "pending"),
        Tool("MobileSAM — Segmentar imagens", "Demonstração remota SAM3 disponível; não é MobileSAM local.", "prithivmlmods-sam3-demo.hf.space", "SAM3_Demo_run_image_segmentation", "segment"),
        Tool("NLLB-200 — Traduzir idiomas", "Modelo de tradução ainda sem endpoint público configurado.", null, null, "pending"),
        Tool("BLIP — Descrever imagens", "Descrição automática de imagens; endpoint ainda por validar.", null, null, "pending"),
        Tool("Phi-4 Multimodal — Imagens e documentos", "Inferência remota necessária; serviço ainda não configurado.", null, null, "pending"),
        Tool("Image Outpaint — Expandir fotografias", "Expansão generativa dos limites da imagem.", "fffiloni-diffusers-image-outpaint.hf.space", "diffusers_image_outpaint_infer", "outpaint"),
        Tool("OpenAI — Gerar imagem", "Geração de imagens através do cérebro OpenAI do JARVIS.", null, null, "openai_generate"),
        Tool("OpenAI — Analisar imagem", "Visão computacional: pergunta ao JARVIS sobre uma fotografia.", null, null, "openai_vision")
    )
    private var selectedTool: Tool? = null

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            selectedImage = uri
            preview.setImageURI(uri)
            status.text = "Imagem selecionada. Escolhe uma ferramenta e executa."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "JARVIS AI Studio"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 24)
            setBackgroundColor(0xFF071521.toInt())
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        content.addView(label("JARVIS • ESTÚDIO DE INTELIGÊNCIA ARTIFICIAL", 18, 0xFF70E5E5.toInt(), true))
        content.addView(label("Seleciona uma imagem para tarefas visuais. A geração FLUX usa apenas texto.", 13, 0xFFD5E5EB.toInt()))
        val pick = Button(this).apply { text = "ESCOLHER FOTOGRAFIA"; setOnClickListener { imagePicker.launch("image/*") } }
        content.addView(pick)
        preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(-1, 230)
        }
        content.addView(preview)
        prompt = EditText(this).apply {
            hint = "Descreve a imagem, edição ou objeto a segmentar"
            setHintTextColor(0xFF78909C.toInt())
            setTextColor(-1)
            setBackgroundColor(0xFF142C3C.toInt())
        }
        content.addView(prompt)
        status = label("PRONTO", 13, 0xFF70E5E5.toInt())
        content.addView(status)
        output = label("", 13, -1)
        content.addView(output)
        tools.forEach { tool ->
            val b = Button(this).apply {
                text = tool.title + if (tool.kind == "pending") "  •  A CONFIGURAR" else "  •  DISPONÍVEL"
                isAllCaps = false
                setOnClickListener {
                    selectedTool = tool
                    status.text = "Selecionado: ${tool.title}"
                    runButton.isEnabled = tool.kind != "pending"
                    if (tool.kind == "pending") output.text = tool.description
                    else output.text = "Confirma a imagem/prompt e toca em EXECUTAR."
                }
            }
            content.addView(b)
        }
        runButton = Button(this).apply {
            text = "EXECUTAR FERRAMENTA"
            isEnabled = false
            setOnClickListener { executeSelected() }
        }
        content.addView(runButton)
        root.addView(scroll)
        setContentView(root)
    }

    private fun executeSelected() {
        val tool = selectedTool ?: return
        if (tool.kind == "pending") return
        if (tool.kind !in listOf("generate", "openai_generate") && selectedImage == null) {
            status.text = "Seleciona primeiro uma fotografia."
            return
        }
        runButton.isEnabled = false
        status.text = "A enviar pedido para o serviço remoto…"
        output.text = ""
        io.execute {
            try {
                val result = if (tool.kind.startsWith("openai_")) callOpenAi(tool) else callGradio(tool)
                runOnUiThread {
                    status.text = "Pedido concluído. Resultado recebido:"
                    output.text = result
                    runButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Falha no serviço: ${e.message ?: "erro desconhecido"}"
                    runButton.isEnabled = true
                }
            }
        }
    }



    /** Uses the secured Render gateway; the OpenAI key never enters the APK. */
    private fun callOpenAi(tool: Tool): String {
        val message = prompt.text.toString().trim().ifBlank {
            if (tool.kind == "openai_generate") "Cria uma imagem futurista para o JARVIS." else "Analisa esta imagem."
        }
        val payload = JSONObject()
            .put("message", message)
            .put("history", JSONArray())
        if (tool.kind == "openai_vision") {
            val uri = selectedImage ?: error("Seleciona uma imagem.")
            val mime = contentResolver.getType(uri) ?: "image/jpeg"
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Não foi possível ler a imagem.")
            require(bytes.size <= 12 * 1024 * 1024) { "A imagem excede 12 MB." }
            payload.put("image", "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        val response = request(
            "https://jarvis-ai-lfc.onrender.com/api/chat",
            "POST",
            payload.toString(),
            "application/json"
        )
        val data = JSONObject(response)
        val images = data.optJSONArray("images")
        if (images != null && images.length() > 0) {
            val encoded = images.optJSONObject(0)?.optString("base64").orEmpty()
            if (encoded.isNotBlank()) {
                val imageBytes = Base64.decode(encoded, Base64.DEFAULT)
                val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                runOnUiThread { if (bitmap != null) preview.setImageBitmap(bitmap) }
            }
        }
        val actions = data.optJSONArray("actions")
        val actionNote = if (actions != null && actions.length() > 0) {
            "\nPedido de ação recebido. A aplicação ainda precisa de apresentar confirmação antes de executar qualquer ação no telemóvel."
        } else ""
        return data.optString("reply", "O JARVIS não recebeu texto de resposta.") + actionNote
    }

    private fun callGradio(tool: Tool): String {
        val space = tool.space ?: error("Serviço não configurado")
        val api = tool.api ?: error("API não configurada")
        val uploaded = if (tool.kind == "generate") null else upload(space, selectedImage!!)
        val data = JSONArray()
        when (tool.kind) {
            "generate" -> {
                val p = prompt.text.toString().ifBlank { "A cinematic futuristic city at sunset, detailed digital art" }
                data.put(p); data.put(1024); data.put(1024); data.put(4); data.put(true)
            }
            "image" -> {
                data.put(uploaded); data.put(prompt.text.toString()); data.put(7); data.put(30)
                data.put(1024); data.put(1024); data.put(42); data.put(false); data.put(30)
            }
            "segment" -> {
                data.put(uploaded); data.put(prompt.text.toString().ifBlank { "person" }); data.put(0.45)
            }
            "outpaint" -> {
                data.put(uploaded); data.put(prompt.text.toString()); data.put(720); data.put(1280)
                data.put("Full"); data.put(50); data.put("Middle"); data.put(8); data.put(10)
                data.put(true); data.put(true); data.put(true); data.put(true)
            }
        }
        val start = request("https://$space/gradio_api/call/$api", "POST",
            JSONObject().put("data", data).toString(), "application/json")
        val event = JSONObject(start).optString("event_id")
        if (event.isBlank()) error("O Space não devolveu um identificador de execução: $start")
        val response = URL("https://$space/gradio_api/call/$api/$event").openConnection() as HttpURLConnection
        response.connectTimeout = 30000
        response.readTimeout = 180000
        response.setRequestProperty("Accept", "text/event-stream")
        val stream = response.inputStream.bufferedReader().use { it.readText() }
        if (response.responseCode !in 200..299) error("HTTP ${response.responseCode}: $stream")
        return stream.take(12000)
    }

    private fun upload(space: String, uri: Uri): String {
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Não foi possível ler a imagem")
        require(bytes.size <= 12 * 1024 * 1024) { "A imagem excede 12 MB." }
        val boundary = "JarvisBoundary${System.currentTimeMillis()}"
        val conn = URL("https://$space/gradio_api/upload").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        conn.outputStream.use { out ->
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"jarvis-image.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
            out.write(bytes)
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        val body = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream).bufferedReader().use { it.readText() }
        if (conn.responseCode !in 200..299) error("Upload HTTP ${conn.responseCode}: $body")
        val arr = JSONArray(body)
        return arr.getString(0)
    }

    private fun request(url: String, method: String, body: String, contentType: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.doOutput = true
        c.connectTimeout = 30000
        c.readTimeout = 60000
        c.setRequestProperty("Content-Type", contentType)
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val response = (if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}: $response")
        return response
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, 10, 0, 10)
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }
}
