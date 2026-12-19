package com.jarvisgpt.android

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.jarvisgpt.android.voice.JarvisVoiceService

class MainActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var status: TextView
    private lateinit var orb: JarvisOrbView
    private var listening = false
    private lateinit var sensorManager: SensorManager
    private var motionEnabled = false
    private var motionStatus: TextView? = null
    private var voiceReceiverRegistered = false
    private val voiceStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            intent?.getStringExtra(JarvisVoiceService.EXTRA_STATUS)?.let { showStatus(it.uppercase()) }
        }
    }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVoice() else showStatus("Permissão do microfone recusada.")
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        startVoice()
        if (!ok) showStatus("Voz ativa. Autoriza a câmara para controlar a lanterna.")
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { launchVoice() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(5, 12, 22)
        window.navigationBarColor = android.graphics.Color.rgb(5, 12, 22)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        dashboard()
    }

    private fun dashboard() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(26))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF050C16.toInt(), 0xFF0B2030.toInt(), 0xFF050C16.toInt()))
        }
        val scroll = ScrollView(this).apply { addView(page) }
        page.addView(text("JARVIS GPT", 13f, 0xFF62E0E2.toInt(), true))
        page.addView(text("O teu assistente pessoal", 23f, -1, true))
        page.addView(text("Criado por Liedson Frank Cuna", 12f, 0xFF8FA8B9.toInt(), false))
        orb = JarvisOrbView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(230), dp(230)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(18); bottomMargin = dp(8)
            }
        }
        page.addView(orb)
        status = text("PRONTO PARA OUVIR", 13f, 0xFF76E5E5.toInt(), true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(5), 0, dp(12))
        }
        page.addView(status)
        page.addView(text("A primeira ativação prepara o reconhecimento de voz. Quando a notificação indicar «Ativo», diz «Jarvis» e depois o teu comando.", 14f, 0xFFD4E1EA.toInt(), false).apply {
            gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(16))
        })
        page.addView(button("ATIVAR MODO MÃOS-LIVRES", true) { activateVoice() }, full())
        page.addView(button("DESATIVAR ESCUTA", false) { stopVoice() },
            full().apply { topMargin = dp(9) })
        page.addView(section("COMANDOS RÁPIDOS"))
        val torch = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        torch.addView(button("Ligar lanterna", false) { runTorch(true) }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        torch.addView(button("Desligar lanterna", false) { runTorch(false) }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        page.addView(torch)
        page.addView(section("INTELIGÊNCIA DE SATÉLITES"))
        page.addView(button("PESQUISAR IMAGENS DE MAPUTO", true) { showSatelliteSearch() },
            full().apply { topMargin = dp(5) })
        page.addView(button("CONSULTAR TEMPO DE MAPUTO", false) { showWeather() },
            full().apply { topMargin = dp(9) })

        page.addView(section("MAPA E LOCALIZAÇÃO"))
        page.addView(button("ABRIR MAPA DE MAPUTO", true) {
            startActivity(Intent(this, GeoapifyMapActivity::class.java))
        }, full().apply { topMargin = dp(5) })

        page.addView(section("PERCEÇÃO DO AMBIENTE"))
        page.addView(button("ABRIR VISÃO INTELIGENTE", true) {
            startActivity(Intent(this, EarthVisionActivity::class.java))
        }, full())
        page.addView(button("ATIVAR SENSORES DE MOVIMENTO", false) {
            motionEnabled = !motionEnabled
            if (motionEnabled) {
                val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                if (accelerometer == null && gyroscope == null) {
                    motionEnabled = false
                    motionStatus?.text = "Este dispositivo não disponibiliza sensores de movimento."
                } else {
                    accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
                    gyroscope?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
                    motionStatus?.text = "Sensores ativos enquanto esta página está aberta."
                }
            } else {
                sensorManager.unregisterListener(this)
                motionStatus?.text = "Sensores de movimento desligados."
            }
        }, full().apply { topMargin = dp(8) })
        motionStatus = text("Sensores desligados.", 12f, 0xFF8FA8B9.toInt(), false).apply {
            setPadding(0, dp(8), 0, 0)
        }
        page.addView(motionStatus)

        page.addView(section("INTELIGÊNCIA ARTIFICIAL E FOTOGRAFIA"))\n        page.addView(button("ABRIR JARVIS AI STUDIO", true) {\n            startActivity(Intent(this, JarvisAiStudioActivity::class.java))\n        }, full().apply { topMargin = dp(5) })\n\n        page.addView(section("CENTRO DE CONTROLO"))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(button("Histórico", false) { showHistory() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        controls.addView(button("Definições", false) { showSettings() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        page.addView(controls)
        page.addView(text("O microfone fica ativo apenas enquanto o serviço de voz está ligado. O reconhecimento offline descarrega o modelo de voz na primeira utilização.", 12f, 0xFF8098A9.toInt(), false).apply {
            setPadding(0, dp(20), 0, 0)
        })
        setContentView(scroll)
    }

    private fun activateVoice() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        else startVoice()
    }
    private fun startVoice() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else launchVoice()
    }
    private fun launchVoice() {
        ContextCompat.startForegroundService(this, Intent(this, JarvisVoiceService::class.java))
        listening = true; orb.setActive(false); showStatus("A PREPARAR VOZ OFFLINE… AGUARDA")
    }
    private fun stopVoice() {
        stopService(Intent(this, JarvisVoiceService::class.java))
        listening = false; orb.setActive(false); showStatus("ESCUTA DESLIGADA")
    }
    private fun runTorch(on: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(Manifest.permission.CAMERA); return
        }
        val result = DeviceCommandRouter(this).executeVoiceCommand(if (on) "Jarvis ligar lanterna" else "Jarvis desligar lanterna")
        showStatus(result.uppercase())
    }
    private fun showSatelliteSearch() {
        showStatus("A PESQUISAR NO COPERNICUS…")
        SatelliteRepository.searchMaputo { result ->
            runOnUiThread {
                result.fold(
                    onSuccess = { scenes ->
                        showStatus("COPERNICUS: ${scenes.size} CENAS ENCONTRADAS")
                        val message = if (scenes.isEmpty()) {
                            "Não foram encontradas imagens Sentinel-2 para Maputo nos últimos 30 dias com até 40% de nuvens. Tenta novamente mais tarde ou alarga o período."
                        } else {
                            scenes.joinToString("\n\n") { scene ->
                                "Cena: ${scene.id}\nData: ${scene.dateTime}\nNuvens: ${scene.cloudCover}\nSatélite: ${scene.platform}" +
                                    (scene.thumbnail?.let { "\nRecurso: $it" } ?: "")
                            }
                        }
                        if (scenes.isEmpty()) {
                            AlertDialog.Builder(this)
                                .setTitle("JARVIS — Imagens Sentinel-2")
                                .setMessage(message)
                                .setPositiveButton("Fechar", null)
                                .show()
                        } else {
                            showSatelliteGallery(scenes)
                        }
                    },
                    onFailure = { error ->
                        showStatus("FALHA NA PESQUISA DE SATÉLITES")
                        AlertDialog.Builder(this)
                            .setTitle("Copernicus indisponível")
                            .setMessage(error.message ?: "Não foi possível consultar o catálogo. Verifica a ligação à internet.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                )
            }
        }
    }


    private fun showSatelliteGallery(scenes: List<SatelliteRepository.Scene>) {
        fun escapeHtml(value: String): String = value
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;")

        val cards = scenes.joinToString("") { scene ->
            val image = scene.thumbnail?.takeIf { it.startsWith("https://") }
            val imageBlock = if (image != null) {
                """<img src="${escapeHtml(image)}" alt="Imagem Sentinel-2" onerror="this.style.display='none';this.nextElementSibling.style.display='block'">
                   <div class="no-image" style="display:none">Pré-visualização indisponível para esta cena.</div>"""
            } else {
                """<div class="no-image">O catálogo não forneceu uma miniatura para esta cena.</div>"""
            }
            """<article class="scene">
                 $imageBlock
                 <div class="meta"><b>${escapeHtml(scene.dateTime)}</b>
                 <span>Nuvens: ${escapeHtml(scene.cloudCover)} • ${escapeHtml(scene.platform)}</span>
                 <small>${escapeHtml(scene.id)}</small></div>
               </article>"""
        }
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              *{box-sizing:border-box}body{margin:0;padding:14px;background:#071521;color:#e8f5f8;font:14px sans-serif}
              h2{color:#72e8e8;font-size:17px;margin:4px 0 6px}p{color:#a9c1cb;margin:0 0 14px}
              .scene{overflow:hidden;margin:0 0 14px;border:1px solid #244656;border-radius:14px;background:#102b3b}
              img{display:block;width:100%;height:190px;object-fit:cover;background:#0a1a25}
              .no-image{padding:30px 14px;text-align:center;color:#a9c1cb;background:#0a1a25}
              .meta{padding:12px;display:grid;gap:6px}.meta b{color:#80eded}
              .meta span{color:#d2e4ea}.meta small{color:#8aa5b2;overflow-wrap:anywhere}
            </style></head><body><h2>MAPUTO • IMAGENS DE SATÉLITE</h2>
            <p>Pré-visualizações disponíveis no catálogo Copernicus Sentinel‑2.</p>$cards
            </body></html>
        """.trimIndent()
        val web = android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            webViewClient = android.webkit.WebViewClient()
            loadDataWithBaseURL("https://jarvis.local/", html, "text/html", "UTF-8", null)
        }
        web.layoutParams = android.view.ViewGroup.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.90f).toInt(),
            (resources.displayMetrics.heightPixels * 0.72f).toInt()
        )
        AlertDialog.Builder(this)
            .setTitle("JARVIS — Galeria Copernicus")
            .setView(web)
            .setPositiveButton("Fechar", null)
            .show()
    }

    private fun showWeather() {
        showStatus("A CONSULTAR METEOROLOGIA…")
        WeatherRepository.fetchMaputo { result ->
            runOnUiThread {
                result.fold(
                    onSuccess = { weather ->
                        showStatus("OPEN-METEO: PREVISÃO RECEBIDA")
                        val message = "Agora em Maputo: ${weather.condition}\n\n" +
                            "Temperatura: ${weather.temperature}\n" +
                            "Sensação térmica: ${weather.apparentTemperature}\n" +
                            "Humidade: ${weather.humidity}\n" +
                            "Vento: ${weather.wind}\n\n" +
                            "Hoje — máxima: ${weather.todayMax} | mínima: ${weather.todayMin}\n" +
                            "Probabilidade máxima de chuva: ${weather.rainChance}\n" +
                            "Nascer do sol: ${weather.sunrise}\n" +
                            "Pôr do sol: ${weather.sunset}\n\n" +
                            "Fuso horário: ${weather.timezone}\nFonte: Open-Meteo"
                        AlertDialog.Builder(this)
                            .setTitle("JARVIS — Meteorologia de Maputo")
                            .setMessage(message)
                            .setPositiveButton("Fechar", null)
                            .show()
                    },
                    onFailure = { error ->
                        showStatus("FALHA NA CONSULTA METEOROLÓGICA")
                        AlertDialog.Builder(this)
                            .setTitle("Open-Meteo indisponível")
                            .setMessage(error.message ?: "Não foi possível consultar a previsão. Verifica a ligação à internet.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                )
            }
        }
    }


    override fun onSensorChanged(event: SensorEvent) {
        if (!motionEnabled) return
        val values = event.values
        val label = when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> "Acelerómetro"
            Sensor.TYPE_GYROSCOPE -> "Giroscópio"
            else -> "Sensor"
        }
        motionStatus?.text = "$label ativo  •  X ${"%.1f".format(values[0])}  Y ${"%.1f".format(values[1])}  Z ${"%.1f".format(values[2])}"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onResume() {
        super.onResume()
        val savedVoiceStatus = getSharedPreferences("jarvis_voice", MODE_PRIVATE).getString("status", null)
        if (listening && savedVoiceStatus != null) showStatus(savedVoiceStatus.uppercase())
        if (!voiceReceiverRegistered) {
            val filter = IntentFilter(JarvisVoiceService.ACTION_STATUS)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(voiceStatusReceiver, filter, RECEIVER_NOT_EXPORTED)
            else {
                @Suppress("DEPRECATION")
                registerReceiver(voiceStatusReceiver, filter)
            }
            voiceReceiverRegistered = true
        }
        if (motionEnabled) {
            sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
    }

    override fun onPause() {
        if (voiceReceiverRegistered) {
            unregisterReceiver(voiceStatusReceiver)
            voiceReceiverRegistered = false
        }
        sensorManager.unregisterListener(this)
        super.onPause()
    }

    private fun showHistory() {
        val content = TextView(this).apply {
            text = JarvisHistory.format(this@MainActivity)
            textSize = 14f
            setTextColor(0xFFE4F5F7.toInt())
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(content) }
        AlertDialog.Builder(this).setTitle("Histórico de comandos")
            .setView(scroll)
            .setNeutralButton("Apagar histórico") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Apagar histórico?")
                    .setMessage("Esta ação apaga os comandos guardados apenas neste telemóvel.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Apagar") { _, _ ->
                        JarvisHistory.clear(this)
                        showHistory()
                    }.show()
            }
            .setPositiveButton("Fechar", null).show()
    }
    private fun showSettings() {
        val mode = if (listening) "ativo" else "desligado"
        AlertDialog.Builder(this).setTitle("Definições do JARVIS")
            .setMessage("Modo de voz: " + mode + "\nIdioma: Português\nReconhecimento: Vosk offline\nCérebro online: servidor Render\n\nPara parar o microfone, toca em Desativar escuta.")
            .setPositiveButton("Fechar", null).show()
    }
    private fun showStatus(value: String) { status.text = value }
    private fun text(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }
    private fun section(value: String) = text(value, 12f, 0xFF65D9DD.toInt(), true).apply {
        setPadding(0, dp(24), 0, dp(9))
    }
    private fun button(value: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 13f
        setTextColor(if (primary) 0xFF04151D.toInt() else 0xFFE4F5F7.toInt())
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(if (primary) 0xFF62E0E2.toInt() else 0xFF142C3C.toInt())
            if (!primary) setStroke(dp(1), 0xFF285365.toInt())
        }
        setOnClickListener { action() }
    }
    private fun full() = LinearLayout.LayoutParams(-1, dp(54))
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

private class JarvisOrbView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var active = false
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400; repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    init { animator.start() }
    fun setActive(value: Boolean) { active = value; invalidate() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height / 2f
        val radius = width * 0.34f * (0.94f + 0.06f * kotlin.math.sin(phase * Math.PI * 2).toFloat())
        paint.shader = RadialGradient(cx, cy, radius * 1.55f,
            intArrayOf(0x8862E0E2.toInt(), 0x3362E0E2, 0x0062E0E2), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * 1.55f, paint); paint.shader = null
        paint.color = if (active) 0xFF1B7887.toInt() else 0xFF17485B.toInt()
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2); paint.color = 0xFF70F2EF.toInt()
        canvas.drawCircle(cx, cy, radius, paint); paint.style = Paint.Style.FILL
        paint.color = 0xFFB7FFFF.toInt()
        val eyeY = cy - radius * 0.12f
        canvas.drawCircle(cx - radius * 0.32f, eyeY, radius * 0.075f, paint)
        canvas.drawCircle(cx + radius * 0.32f, eyeY, radius * 0.075f, paint)
        paint.color = 0xFF8AF0EC.toInt(); paint.strokeWidth = dp(3); paint.style = Paint.Style.STROKE
        canvas.drawArc(android.graphics.RectF(cx-radius*.24f, cy+radius*.10f, cx+radius*.24f, cy+radius*.48f), 20f, 140f, false, paint)
        paint.style = Paint.Style.FILL; paint.textAlign = Paint.Align.CENTER; paint.textSize = dp(10)
        paint.color = 0xFF9CEFED.toInt()
        canvas.drawText(if (active) "A OUVIR" else "JARVIS", cx, cy + radius * 1.48f, paint)
    }
    private fun dp(v: Int) = v * resources.displayMetrics.density
}
