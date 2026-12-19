package com.jarvisgpt.android

import android.Manifest
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.jarvisgpt.android.voice.JarvisVoiceService
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private object Palette {
    val BG_TOP = 0xFF02060B.toInt()
    val BG_MID = 0xFF081A2A.toInt()
    val BG_BOTTOM = 0xFF03080E.toInt()
    val CARD = 0xE60B1E2D.toInt()
    val CARD_STROKE = 0xFF1B4558.toInt()
    val CYAN = 0xFF38E8F5.toInt()
    val ON_CYAN = 0xFF03161C.toInt()
    val TEXT = 0xFFE6F6FA.toInt()
    val MUTED = 0xFF8FB0C0.toInt()
    val BUTTON = 0xFF10293A.toInt()
    val BUTTON_STROKE = 0xFF2A6075.toInt()
    val GOLD = 0xFFFFC857.toInt()
    val AMBER = 0xFFFF9F43.toInt()
    val GREEN = 0xFF3DF2A0.toInt()
    val VIOLET = 0xFFB48CFF.toInt()
    val RED = 0xFFFF5470.toInt()
    val SLATE = 0xFF5E8696.toInt()

    fun stateColor(state: JarvisOrbView.State): Int = when (state) {
        JarvisOrbView.State.OFF -> SLATE
        JarvisOrbView.State.PREPARING -> AMBER
        JarvisOrbView.State.WAKE -> CYAN
        JarvisOrbView.State.LISTENING -> GREEN
        JarvisOrbView.State.THINKING -> VIOLET
        JarvisOrbView.State.SPEAKING -> GOLD
        JarvisOrbView.State.ERROR -> RED
    }
}

private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

class MainActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var status: TextView
    private lateinit var orb: JarvisOrbView
    private lateinit var replyCard: LinearLayout
    private lateinit var replyText: TextView
    private var listening = false
    private lateinit var sensorManager: SensorManager
    private var motionEnabled = false
    private var motionStatus: TextView? = null
    private var voiceReceiverRegistered = false
    private var testTts: TextToSpeech? = null
    private val voiceStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            intent.getStringExtra(JarvisVoiceService.EXTRA_STATE)?.let { applyVoiceState(it) }
            intent.getStringExtra(JarvisVoiceService.EXTRA_STATUS)?.let { showStatus(it.uppercase()) }
            intent.getStringExtra(JarvisVoiceService.EXTRA_REPLY)?.let { showReply(it) }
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
        window.statusBarColor = Palette.BG_TOP
        window.navigationBarColor = Palette.BG_BOTTOM
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        dashboard()
    }

    private fun dashboard() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(30))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Palette.BG_TOP, Palette.BG_MID, Palette.BG_BOTTOM))
            addView(page)
        }

        page.addView(text("J.A.R.V.I.S", 26f, Palette.CYAN, true).apply { letterSpacing = 0.28f })
        page.addView(text("O teu assistente pessoal", 14f, Palette.TEXT, false))
        page.addView(text("Criado por Liedson Frank Cuna", 11f, Palette.MUTED, false).apply {
            setPadding(0, dp(2), 0, 0)
        })

        orb = JarvisOrbView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(260), dp(260)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            }
        }
        page.addView(orb)

        status = text("PRONTO PARA OUVIR", 12f, Palette.CYAN, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = chipBackground(Palette.CYAN)
        }
        page.addView(status, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(2)
        })

        replyCard = card("ÚLTIMA RESPOSTA").apply { visibility = View.GONE }
        replyText = text("", 14f, Palette.TEXT, false)
        replyCard.addView(replyText)
        page.addView(replyCard, cardParams())

        val voice = card("CONTROLO DE VOZ")
        voice.addView(text("Diz «Jarvis» e depois o teu comando. A primeira ativação prepara o reconhecimento offline.", 13f, Palette.MUTED, false).apply {
            setPadding(0, 0, 0, dp(12))
        })
        voice.addView(button("ATIVAR MODO MÃOS-LIVRES", true) { activateVoice() }, full())
        val voiceRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        voiceRow.addView(button("Testar voz", false) { testVoice() },
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        voiceRow.addView(button("Desativar escuta", false) { stopVoice() },
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        voice.addView(voiceRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
        page.addView(voice, cardParams())

        val quick = card("COMANDOS RÁPIDOS")
        val torch = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        torch.addView(button("Ligar lanterna", false) { runTorch(true) }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        torch.addView(button("Desligar lanterna", false) { runTorch(false) }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        quick.addView(torch)
        page.addView(quick, cardParams())

        val sat = card("INTELIGÊNCIA DE SATÉLITES")
        sat.addView(button("PESQUISAR IMAGENS DE MAPUTO", true) { showSatelliteSearch() }, full())
        sat.addView(button("CONSULTAR TEMPO DE MAPUTO", false) { showWeather() }, full().apply { topMargin = dp(9) })
        page.addView(sat, cardParams())

        val map = card("MAPA E LOCALIZAÇÃO")
        map.addView(button("ABRIR MAPA DE MAPUTO", true) {
            startActivity(Intent(this, GeoapifyMapActivity::class.java))
        }, full())
        page.addView(map, cardParams())

        val env = card("PERCEÇÃO DO AMBIENTE")
        env.addView(button("ABRIR VISÃO INTELIGENTE", true) {
            startActivity(Intent(this, EarthVisionActivity::class.java))
        }, full())
        env.addView(button("ATIVAR SENSORES DE MOVIMENTO", false) {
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
        }, full().apply { topMargin = dp(9) })
        motionStatus = text("Sensores desligados.", 12f, Palette.MUTED, false).apply {
            setPadding(0, dp(8), 0, 0)
        }
        env.addView(motionStatus)
        page.addView(env, cardParams())

        val control = card("CENTRO DE CONTROLO")
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(button("Histórico", false) { showHistory() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        controls.addView(button("Definições", false) { showSettings() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        control.addView(controls)
        page.addView(control, cardParams())

        page.addView(text("O microfone só fica ativo enquanto o serviço de voz está ligado. O modelo de reconhecimento vem dentro da app e é preparado na primeira utilização.", 11f, Palette.MUTED, false).apply {
            setPadding(dp(4), dp(18), dp(4), 0)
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
        listening = true; setOrbState(JarvisOrbView.State.PREPARING); showStatus("A PREPARAR VOZ OFFLINE… AGUARDA")
    }
    private fun stopVoice() {
        stopService(Intent(this, JarvisVoiceService::class.java))
        listening = false; setOrbState(JarvisOrbView.State.OFF); showStatus("ESCUTA DESLIGADA")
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
                        AlertDialog.Builder(this, R.style.JarvisDialog)
                            .setTitle("JARVIS — Imagens Sentinel-2")
                            .setMessage(message)
                            .setPositiveButton("Fechar", null)
                            .show()
                    },
                    onFailure = { error ->
                        showStatus("FALHA NA PESQUISA DE SATÉLITES")
                        AlertDialog.Builder(this, R.style.JarvisDialog)
                            .setTitle("Copernicus indisponível")
                            .setMessage(error.message ?: "Não foi possível consultar o catálogo. Verifica a ligação à internet.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                )
            }
        }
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
                        AlertDialog.Builder(this, R.style.JarvisDialog)
                            .setTitle("JARVIS — Meteorologia de Maputo")
                            .setMessage(message)
                            .setPositiveButton("Fechar", null)
                            .show()
                    },
                    onFailure = { error ->
                        showStatus("FALHA NA CONSULTA METEOROLÓGICA")
                        AlertDialog.Builder(this, R.style.JarvisDialog)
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
        val prefs = getSharedPreferences("jarvis_voice", MODE_PRIVATE)
        val savedVoiceStatus = prefs.getString("status", null)
        if (listening && savedVoiceStatus != null) showStatus(savedVoiceStatus.uppercase())
        if (listening) prefs.getString("state", null)?.let { applyVoiceState(it) }
        prefs.getString("last_reply", null)?.let { showReply(it) }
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

    override fun onDestroy() {
        try { testTts?.stop(); testTts?.shutdown() } catch (_: Exception) {}
        testTts = null
        super.onDestroy()
    }

    private fun showHistory() {
        val content = TextView(this).apply {
            text = JarvisHistory.format(this@MainActivity)
            textSize = 14f
            setTextColor(0xFFE4F5F7.toInt())
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(content) }
        AlertDialog.Builder(this, R.style.JarvisDialog).setTitle("Histórico de comandos")
            .setView(scroll)
            .setNeutralButton("Apagar histórico") { _, _ ->
                AlertDialog.Builder(this, R.style.JarvisDialog)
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
        AlertDialog.Builder(this, R.style.JarvisDialog).setTitle("Definições do JARVIS")
            .setMessage("Modo de voz: " + mode + "\nIdioma: Português\nReconhecimento: Vosk offline\nCérebro online: servidor Render\n\nPara parar o microfone, toca em Desativar escuta.")
            .setPositiveButton("Fechar", null).show()
    }
    private fun showStatus(value: String) { status.text = value }

    private fun showReply(value: String) {
        if (value.isBlank()) return
        replyText.text = value
        replyCard.visibility = View.VISIBLE
    }

    private fun setOrbState(state: JarvisOrbView.State) {
        orb.setState(state)
        val color = Palette.stateColor(state)
        status.setTextColor(color)
        status.background = chipBackground(color)
    }

    private fun applyVoiceState(value: String) {
        val state = when (value) {
            JarvisVoiceService.STATE_PREPARING -> JarvisOrbView.State.PREPARING
            JarvisVoiceService.STATE_WAKE -> JarvisOrbView.State.WAKE
            JarvisVoiceService.STATE_LISTENING -> JarvisOrbView.State.LISTENING
            JarvisVoiceService.STATE_THINKING -> JarvisOrbView.State.THINKING
            JarvisVoiceService.STATE_SPEAKING -> JarvisOrbView.State.SPEAKING
            JarvisVoiceService.STATE_ERROR -> JarvisOrbView.State.ERROR
            else -> JarvisOrbView.State.OFF
        }
        setOrbState(state)
    }

    private fun resetIdleUi() {
        if (listening) {
            setOrbState(JarvisOrbView.State.WAKE)
            showStatus("RECONHECIMENTO ATIVO — DIZ «JARVIS»")
        } else {
            setOrbState(JarvisOrbView.State.OFF)
            showStatus("PRONTO PARA OUVIR")
        }
    }

    /** Teste direto da voz, independente do reconhecimento: diz logo se o telemóvel consegue falar. */
    private fun testVoice() {
        showStatus("A TESTAR A VOZ…")
        setOrbState(JarvisOrbView.State.PREPARING)
        try { testTts?.shutdown() } catch (_: Exception) {}
        testTts = null
        var created: TextToSpeech? = null
        created = TextToSpeech(this) { code -> onTestVoiceInit(created, code) }
        testTts = created
    }

    private fun onTestVoiceInit(engine: TextToSpeech?, code: Int) {
        if (code != TextToSpeech.SUCCESS || engine == null) {
            setOrbState(JarvisOrbView.State.ERROR)
            showStatus("MOTOR DE VOZ INDISPONÍVEL")
            showVoiceHelp("O motor de voz do telemóvel não iniciou.")
            return
        }
        val locale = listOf(
            Locale.forLanguageTag("pt-PT"),
            Locale.forLanguageTag("pt-BR"),
            Locale.forLanguageTag("pt")
        ).firstOrNull { engine.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE }
        if (locale == null) {
            setOrbState(JarvisOrbView.State.ERROR)
            showStatus("SEM VOZ PORTUGUESA INSTALADA")
            showVoiceHelp("Falta instalar a voz em português.")
            return
        }
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        } catch (_: Exception) {}
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                runOnUiThread { resetIdleUi() }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread {
                    setOrbState(JarvisOrbView.State.ERROR)
                    showStatus("ERRO NA REPRODUÇÃO DA VOZ")
                }
            }
        })
        setOrbState(JarvisOrbView.State.SPEAKING)
        showStatus("A FALAR…")
        val result = engine.speak("Olá! A minha voz está a funcionar.", TextToSpeech.QUEUE_FLUSH, null, "jarvis-test")
        if (result == TextToSpeech.ERROR) {
            setOrbState(JarvisOrbView.State.ERROR)
            showStatus("O MOTOR DE VOZ RECUSOU O ÁUDIO")
            showVoiceHelp("O motor de voz recusou reproduzir o áudio.")
        }
    }

    private fun showVoiceHelp(reason: String) {
        AlertDialog.Builder(this, R.style.JarvisDialog)
            .setTitle("Voz do telemóvel")
            .setMessage(reason + "\n\nAbre as definições de «Saída de texto para voz», escolhe «Serviços de voz do Google» e instala os dados do idioma Português. Depois volta e toca em «Testar voz».")
            .setPositiveButton("Abrir definições") { _, _ -> openTtsSettings() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun openTtsSettings() {
        val options = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
            Intent(android.provider.Settings.ACTION_SETTINGS)
        )
        for (intent in options) {
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {}
        }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun card(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(16))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(Palette.CARD)
            setStroke(dp(1), Palette.CARD_STROKE)
        }
        addView(text(title, 11f, Palette.CYAN, true).apply {
            letterSpacing = 0.2f
            setPadding(0, 0, 0, dp(10))
        })
    }

    private fun cardParams() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }

    private fun chipBackground(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(22).toFloat()
        setColor(withAlpha(color, 0x22))
        setStroke(dp(1), withAlpha(color, 0x99))
    }

    private fun button(value: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 13f; letterSpacing = 0.04f
        setTypeface(typeface, Typeface.BOLD)
        stateListAnimator = null
        elevation = 0f
        setTextColor(if (primary) Palette.ON_CYAN else Palette.TEXT)
        val shape = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            if (primary) setColor(Palette.CYAN)
            else {
                setColor(Palette.BUTTON)
                setStroke(dp(1), Palette.BUTTON_STROKE)
            }
        }
        background = RippleDrawable(ColorStateList.valueOf(withAlpha(Palette.CYAN, 0x44)), shape, null)
        setOnClickListener { action() }
    }

    private fun full() = LinearLayout.LayoutParams(-1, dp(54))
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

private class JarvisOrbView(context: Context) : View(context) {
    enum class State { OFF, PREPARING, WAKE, LISTENING, THINKING, SPEAKING, ERROR }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var state = State.OFF
    private var color = Palette.stateColor(State.OFF)
    private var energy = 0.1f
    private var t = 0f
    private var colorAnimator: ValueAnimator? = null
    private var dash: DashPathEffect? = null
    private var dashFor = 0f
    private val loop = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 8000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!loop.isStarted) loop.start()
    }

    override fun onDetachedFromWindow() {
        loop.cancel()
        colorAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    fun setState(value: State) {
        if (value == state) return
        state = value
        colorAnimator?.cancel()
        colorAnimator = ValueAnimator.ofArgb(color, Palette.stateColor(value)).apply {
            duration = 450
            addUpdateListener {
                color = it.animatedValue as Int
                invalidate()
            }
            start()
        }
    }

    private fun energyTarget(): Float = when (state) {
        State.OFF -> 0.06f
        State.PREPARING -> 0.35f
        State.WAKE -> 0.2f
        State.LISTENING -> 0.85f
        State.THINKING -> 0.5f
        State.SPEAKING -> 1f
        State.ERROR -> 0.1f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val base = min(width, height) / 2f
        if (base <= 0f) return
        val twoPi = 2f * PI.toFloat()
        val phase = t * twoPi
        energy += (energyTarget() - energy) * 0.08f
        val pulse = 1f + (0.025f + 0.03f * energy) * sin(phase * 3f)

        // brilho exterior
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx, cy, base,
            intArrayOf(withAlpha(color, (70 + 110 * energy).toInt()), withAlpha(color, 0x22), withAlpha(color, 0)),
            floatArrayOf(0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, base, paint)
        paint.shader = null

        // anel exterior tracejado
        val rOuter = base * 0.92f
        if (dash == null || dashFor != base) {
            val seg = (twoPi * rOuter) / 48f
            dash = DashPathEffect(floatArrayOf(seg * 0.6f, seg * 0.4f), 0f)
            dashFor = base
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)
        paint.color = withAlpha(color, 0xAA)
        paint.pathEffect = dash
        canvas.save()
        canvas.rotate(t * 360f, cx, cy)
        canvas.drawCircle(cx, cy, rOuter, paint)
        canvas.restore()
        paint.pathEffect = null

        // arcos intermédios
        val rMid = base * 0.78f
        oval.set(cx - rMid, cy - rMid, cx + rMid, cy + rMid)
        paint.strokeWidth = dp(3.5f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = color
        canvas.save()
        canvas.rotate(-t * 720f, cx, cy)
        for (i in 0 until 3) canvas.drawArc(oval, i * 120f, 70f, false, paint)
        canvas.restore()

        // anel interior fino
        val rInner = base * 0.66f
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = dp(1f)
        paint.color = withAlpha(color, 0x66)
        canvas.drawCircle(cx, cy, rInner, paint)

        // arco de varrimento ao preparar ou pensar
        if (state == State.PREPARING || state == State.THINKING) {
            oval.set(cx - rInner, cy - rInner, cx + rInner, cy + rInner)
            paint.strokeWidth = dp(3f)
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = ColorUtils.blendARGB(color, Color.WHITE, 0.5f)
            canvas.save()
            canvas.rotate(t * 1440f, cx, cy)
            canvas.drawArc(oval, 0f, 100f, false, paint)
            canvas.restore()
            paint.strokeCap = Paint.Cap.BUTT
        }

        // onda expansiva ao ouvir ou falar
        if (state == State.LISTENING || state == State.SPEAKING) {
            val k = (t * 3f) % 1f
            paint.strokeWidth = dp(2f)
            paint.color = withAlpha(color, (170 * (1f - k)).toInt())
            canvas.drawCircle(cx, cy, base * (0.40f + 0.50f * k), paint)
        }

        // barras de áudio
        val bars = 56
        val r0 = base * 0.50f
        paint.strokeWidth = dp(2.5f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = withAlpha(color, 0xE0)
        for (i in 0 until bars) {
            val a = (i.toFloat() / bars) * twoPi
            val wave = abs(sin(phase * 9f + i * 0.55f)) * 0.6f + abs(sin(phase * 5f - i * 0.9f)) * 0.4f
            val len = base * (0.012f + 0.17f * energy * wave)
            val c = cos(a)
            val s = sin(a)
            canvas.drawLine(cx + c * r0, cy + s * r0, cx + c * (r0 + len), cy + s * (r0 + len), paint)
        }
        paint.strokeCap = Paint.Cap.BUTT

        // núcleo
        val rCore = base * 0.36f * pulse
        val light = ColorUtils.blendARGB(color, Color.WHITE, 0.65f)
        val dark = ColorUtils.blendARGB(color, Color.BLACK, 0.55f)
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - rCore * 0.25f, cy - rCore * 0.25f, rCore * 1.3f,
            intArrayOf(light, color, dark), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, rCore, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)
        paint.color = light
        canvas.drawCircle(cx, cy, rCore, paint)

        // marca "J" no centro
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textSize = rCore * 1.05f
        paint.color = 0xFF03121A.toInt()
        val label = if (state == State.ERROR) "!" else "J"
        canvas.drawText(label, cx, cy + paint.textSize * 0.35f, paint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
}
