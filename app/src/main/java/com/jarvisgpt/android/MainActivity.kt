package com.jarvisgpt.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.jarvisgpt.android.voice.JarvisVoiceService
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var active = false
    private var waiting = false
    private var pendingTorchCommand: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val router by lazy { DeviceCommandRouter(this) }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startHandsFree() else speak("Preciso da permissão do microfone.")
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingTorchCommand
        pendingTorchCommand = null
        if (granted && pending != null) router.execute(pending) { speak(it) }
        else if (!granted) speak("A permissão da câmara é necessária para usar a lanterna.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        status = TextView(this).apply { text = "JARVIS GPT\nPronto"; textSize = 20f; setPadding(24, 36, 24, 24) }
        val start = Button(this).apply {
            text = "Ativar mãos-livres"
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                else startHandsFree()
            }
        }
        val stop = Button(this).apply { text = "Parar escuta"; setOnClickListener { stopHandsFree(); speak("Escuta desligada.") } }
        val access = Button(this).apply { text = "Configurar controlo do ecrã"; setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
        setContentView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,24,24,24); addView(status); addView(start); addView(stop); addView(access) })
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) tts?.language = Locale.forLanguageTag("pt-PT")
    }

    private fun startHandsFree() {
        if (active) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { speak("Reconhecimento de voz indisponível neste telemóvel."); return }
        active = true
        ContextCompat.startForegroundService(this, Intent(this, JarvisVoiceService::class.java))
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { show("À escuta. Diz Jarvis.") }
            override fun onBeginningOfSpeech() { show("A reconhecer voz…") }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { show("A processar…") }
            override fun onError(error: Int) { if (active) handler.postDelayed({ listen() }, 700) }
            override fun onResults(results: Bundle?) { handle(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()) }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speak("Mãos-livres ativado. Diz Jarvis.")
        handler.postDelayed({ listen() }, 1000)
    }

    private fun listen() {
        if (!active) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try { recognizer?.startListening(intent) } catch (_: Exception) { handler.postDelayed({ listen() }, 1000) }
    }

    private fun handle(raw: String) {
        val text = raw.trim().lowercase(Locale.ROOT)
        if (text.isBlank()) { handler.postDelayed({ listen() }, 300); return }
        show("Ouvi: $raw")
        val wake = text.indexOf("jarvis")
        if (wake >= 0) {
            val command = text.substring(wake + 6).trim()
            if (command.isBlank()) {
                waiting = true
                speak("Estou a ouvir. Qual é o comando?")
                handler.postDelayed({ listen() }, 1100)
            } else { waiting = false; runCommand(command) }
        } else if (waiting) { waiting = false; runCommand(text) }
        else handler.postDelayed({ listen() }, 300)
    }

    private fun runCommand(command: String) {
        val normalized = command.lowercase(Locale.ROOT)
        if ((normalized.contains("lanterna") || normalized.contains("flashlight")) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingTorchCommand = command
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        val found = router.execute(command) { speak(it) }
        if (!found) speak("Ainda não reconheço esse comando. Experimenta abrir WhatsApp, abrir Wi-Fi, abrir Bluetooth, abrir câmara, ligar lanterna, aumentar volume, diminuir volume, ligar para um número ou escrever SMS para um número.")
        handler.postDelayed({ listen() }, 1400)
    }

    private fun speak(text: String) {
        show(text)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-response")
    }

    private fun show(text: String) { if (::status.isInitialized) status.text = "JARVIS GPT\n$text" }

    private fun stopHandsFree() {
        active = false; waiting = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel(); recognizer?.destroy(); recognizer = null
        stopService(Intent(this, JarvisVoiceService::class.java))
        show("Escuta desligada.")
    }

    override fun onDestroy() {
        stopHandsFree(); tts?.stop(); tts?.shutdown()
        super.onDestroy()
    }
}