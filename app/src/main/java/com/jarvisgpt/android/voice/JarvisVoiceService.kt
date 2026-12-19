package com.jarvisgpt.android.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.AudioAttributes
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import com.jarvisgpt.android.DeviceCommandRouter
import com.jarvisgpt.android.JarvisHistory
import com.jarvisgpt.android.MainActivity
import com.jarvisgpt.android.R
import com.jarvisgpt.android.SatelliteRepository
import com.jarvisgpt.android.WeatherRepository
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import kotlin.math.sqrt

/**
 * Offline Vosk wake-word + command recognition. The Portuguese acoustic model
 * is bundled in the APK and extracted once into this app's private storage.
 * Microphone use is visible through this foreground service notification.
 */
class JarvisVoiceService : Service(), TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var ttsReady = false
    @Volatile private var ttsInitCompleted = false
    @Volatile private var ttsSpeaking = false
    @Volatile private var wakeListening = false
    private val pendingSpeech = SpeechQueue()
    private val ttsInitTimeout = Runnable {
        if (!ttsInitCompleted && running) {
            ttsInitCompleted = true
            ttsReady = false
            pendingSpeech.clear()
            Log.e(TAG, "TTS initialization timed out after ${TTS_INIT_TIMEOUT_MS}ms")
            updateNotification("Tempo esgotado ao iniciar a voz Android (8 s). Verifica o motor TTS e os dados de voz.")
            if (model != null) beginWakeListening()
        }
    }
    private var speechWatchdog: Runnable? = null
    private var tts: TextToSpeech? = null
    private var model: Model? = null
    private var recorder: AudioRecord? = null
    private var nextMode = MODE_WAKE
    private val sampleRate = 16000
    private val bufferSize by lazy { maxOf(AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096) }
    private val router by lazy { DeviceCommandRouter(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        createNotification()
        tts = TextToSpeech(this, this)
        main.postDelayed(ttsInitTimeout, TTS_INIT_TIMEOUT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            updateNotification("A preparar reconhecimento offline…")
            worker.execute {
                try {
                    updateNotification("A preparar o modelo português offline…")
                    val directory = ensurePortugueseModel()
                    if (!running) return@execute
                    model = Model(directory.absolutePath)
                    updateNotification("Voz offline pronta — diz «Jarvis»")
                    if (ttsReady) speak("JARVIS pronto. Estou a ouvir.")
                    else beginWakeListening()
                } catch (error: Exception) {
                    val detail = error.message?.take(100) ?: error.javaClass.simpleName
                    updateNotification("Falha ao preparar voz: $detail")
                    speak("Falha ao preparar a voz offline. $detail")
                }
            }
        }
        return START_STICKY
    }

    override fun onInit(status: Int) {
        Log.i(TAG, "TextToSpeech onInit status=$status")
        if (ttsInitCompleted) return
        ttsInitCompleted = true
        main.removeCallbacks(ttsInitTimeout)
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false
            pendingSpeech.clear()
            updateNotification("TTS indisponível — reconhecimento continua ativo")
            if (model != null) beginWakeListening()
            return
        }

        val engine = tts
        if (engine == null) {
            ttsReady = false
            pendingSpeech.clear()
            updateNotification("TTS indisponível — reconhecimento continua ativo")
            if (model != null) beginWakeListening()
            return
        }

        // Select only a language that the installed Android TTS engine confirms it can speak.
        val language = TtsLanguagePolicy.candidates(Locale.getDefault()).firstOrNull { candidate ->
            engine.setLanguage(candidate) >= TextToSpeech.LANG_AVAILABLE
        }

        if (language == null) {
            ttsReady = false
            pendingSpeech.clear()
            updateNotification("Sem voz portuguesa instalada — reconhecimento continua ativo")
            if (model != null) beginWakeListening()
            return
        }

        try {
            engine.setSpeechRate(0.92f)
            engine.setPitch(1.0f)
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        } catch (error: Exception) {
            ttsReady = false
            pendingSpeech.clear()
            updateNotification("TTS falhou — reconhecimento continua ativo")
            if (model != null) beginWakeListening()
            return
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                Log.i(TAG, "TTS utterance started id=$utteranceId")
                main.post { ttsSpeaking = true; updateNotification("JARVIS A FALAR…") }
            }

            override fun onDone(utteranceId: String?) {
                Log.i(TAG, "TTS utterance completed id=$utteranceId")
                main.post {
                    speechWatchdog?.let { main.removeCallbacks(it) }
                    speechWatchdog = null
                    finishSpeechAndContinue()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                Log.e(TAG, "TTS utterance failed id=$utteranceId")
                main.post {
                    speechWatchdog?.let { main.removeCallbacks(it) }
                    speechWatchdog = null
                    updateNotification("Falha na reprodução. Verifica o volume e o motor de voz.")
                    finishSpeechAndContinue()
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.e(TAG, "TTS utterance failed id=$utteranceId code=$errorCode")
                main.post {
                    speechWatchdog?.let { main.removeCallbacks(it) }
                    speechWatchdog = null
                    updateNotification("Erro de áudio TTS ($errorCode). Verifica o volume e o motor de voz.")
                    finishSpeechAndContinue()
                }
            }
        })

        ttsReady = true
        Log.i(TAG, "TTS ready with locale=${language.toLanguageTag()}")
        updateNotification("Voz portuguesa pronta (${language.displayName})")
        val waitingMessage = pendingSpeech.poll()
        if (waitingMessage != null) speak(waitingMessage)
        else if (model != null) beginWakeListening()
    }

    private fun ensurePortugueseModel(): File {
        val target = File(filesDir, MODEL_DIR)
        if (File(target, "final.mdl").exists()) return target
        val staging = File(filesDir, "$MODEL_DIR-installing")
        staging.deleteRecursively()
        val root = staging.canonicalFile
        staging.mkdirs()
        updateNotification("A instalar o modelo de voz no armazenamento do JARVIS…")
        // The model ZIP is bundled in the APK by the GitHub Actions build.
        // No first-run network download is required on the user's phone.
        ZipInputStream(BufferedInputStream(assets.open(MODEL_ASSET))).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val out = File(staging, entry.name).canonicalFile
                require(out.path.startsWith(root.path + File.separator)) { "Entrada ZIP inválida" }
                if (entry.isDirectory) out.mkdirs()
                else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { zip.copyTo(it) }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val extracted = File(staging, MODEL_DIR)
        if (!File(extracted, "final.mdl").exists()) {
            staging.deleteRecursively()
            error("Modelo de voz incompleto ou ZIP inválido")
        }
        target.deleteRecursively()
        if (!extracted.renameTo(target)) {
            extracted.copyRecursively(target, overwrite = true)
        }
        staging.deleteRecursively()
        if (!File(target, "final.mdl").exists()) error("Não foi possível instalar o modelo de voz")
        return target
    }

    private fun beginWakeListening() {
        if (!running || model == null || wakeListening) return
        wakeListening = true
        updateNotification("A ouvir — diz «Jarvis»")
        worker.execute {
            var wakeRecognizer: Recognizer? = null
            try {
                val activeWakeRecognizer = Recognizer(model, sampleRate.toFloat(), "[\"jarvis\", \"ola jarvis\", \"olá jarvis\"]")
                wakeRecognizer = activeWakeRecognizer
                val audio = createRecorder()
                recorder = audio
                audio.startRecording()
                check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "O microfone não começou a gravar" }
                val buffer = ByteArray(bufferSize)
                while (running) {
                    val count = audio.read(buffer, 0, buffer.size)
                    if (count < 0) throw IOException("Erro de leitura do microfone: $count")
                    if (count == 0) continue
                    val accepted = activeWakeRecognizer.acceptWaveForm(buffer, count)
                    val json = if (accepted) activeWakeRecognizer.result else activeWakeRecognizer.partialResult
                    val heard = JSONObject(json).optString(if (accepted) "text" else "partial")
                    if (heard.contains("jarvis", ignoreCase = true)) {
                        nextMode = MODE_COMMAND
                        updateNotification("Jarvis ativado — prepara o comando")
                        releaseRecorder()
                        activeWakeRecognizer.close()
                        wakeRecognizer = null
                        if (ttsReady) {
                            speak("Estou a ouvir.")
                        } else {
                            updateNotification("TTS indisponível — a ouvir o comando sem resposta falada")
                            beginCommandCapture()
                        }
                        return@execute
                    }
                }
            } catch (error: Exception) {
                if (running) updateNotification("Falha no microfone: ${error.message?.take(70) ?: error.javaClass.simpleName}")
            } finally {
                try { wakeRecognizer?.close() } catch (_: Exception) {}
                releaseRecorder()
                wakeListening = false
            }
        }
    }

    private fun beginCommandCapture() {
        if (!running || model == null) return
        updateNotification("A ouvir o teu comando…")
        worker.execute {
            var recognizer: Recognizer? = null
            var command = ""
            try {
                val commandRecognizer = Recognizer(model, sampleRate.toFloat())
                recognizer = commandRecognizer
                val audio = createRecorder()
                recorder = audio
                audio.startRecording()
                check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "O microfone não começou a gravar" }
                val buffer = ByteArray(bufferSize)
                var voiceStarted = false
                var silenceMs = 0L
                var elapsedMs = 0L
                while (running && elapsedMs < 18000L) {
                    val count = audio.read(buffer, 0, buffer.size)
                    if (count < 0) throw IOException("Erro de leitura do microfone: $count")
                    if (count == 0) continue
                    val duration = count * 1000L / (sampleRate * 2L)
                    elapsedMs += duration
                    val level = rms(buffer, count)
                    if (level > 550.0) { voiceStarted = true; silenceMs = 0L }
                    else if (voiceStarted) silenceMs += duration
                    commandRecognizer.acceptWaveForm(buffer, count)
                    if (voiceStarted && silenceMs >= 1200L) break
                }
                val finalJson = commandRecognizer.finalResult
                command = JSONObject(finalJson).optString("text").trim()
            } catch (error: Exception) {
                updateNotification("Falha ao captar comando: ${error.message?.take(70) ?: error.javaClass.simpleName}")
                command = ""
            } finally {
                try { recognizer?.close() } catch (_: Exception) {}
                releaseRecorder()
            }
            if (!running) return@execute
            if (command.isBlank()) {
                nextMode = MODE_WAKE
                speak("Não percebi. Diz Jarvis novamente.")
            } else if (handleIntegratedApiCommand(command)) {
                return@execute
            } else {
                val localResponse = router.executeVoiceCommand(command)
                val response = if (localResponse.startsWith("Ainda não reconheço")) {
                    val onlineReply = if (hasValidatedInternet()) askOnlineBrain(command) else null
                    (onlineReply ?: offlineFallback(command)).also {
                        JarvisHistory.add(applicationContext, command, it)
                    }
                } else localResponse
                nextMode = MODE_WAKE
                speak(response)
            }
        }
    }



    /**
     * Lets the hands-free assistant query the two APIs already integrated in the Android app.
     * No request is routed through the separate MCP server.
     */
    private fun handleIntegratedApiCommand(rawCommand: String): Boolean {
        val command = rawCommand.lowercase(Locale.ROOT)

        if (command.contains("satélite") || command.contains("satelite") ||
            command.contains("copernicus") || command.contains("imagem da terra")) {
            nextMode = MODE_WAKE
            updateNotification("A pesquisar imagens Sentinel-2 de Maputo…")
            SatelliteRepository.searchMaputo { result ->
                val response = result.fold(
                    onSuccess = { scenes ->
                        if (scenes.isEmpty()) {
                            "Não encontrei imagens Sentinel-2 de Maputo nos últimos 30 dias com o limite de nuvens definido."
                        } else {
                            val latest = scenes.first()
                            "Encontrei ${scenes.size} imagens de satélite. A primeira cena é de ${latest.dateTime}. " +
                                "Cobertura de nuvens: ${latest.cloudCover}. Satélite: ${latest.platform}."
                        }
                    },
                    onFailure = { error ->
                        "Não consegui consultar o Copernicus. ${error.message?.take(120) ?: "Verifica a Internet."}"
                    }
                )
                JarvisHistory.add(applicationContext, rawCommand, response)
                speak(response)
            }
            return true
        }

        if (command.contains("meteorologia") || command.contains("previsão") ||
            command.contains("previsao") || command.contains("tempo em maputo") ||
            command == "tempo" || command.contains("que tempo faz")) {
            nextMode = MODE_WAKE
            updateNotification("A consultar Open-Meteo para Maputo…")
            WeatherRepository.fetchMaputo { result ->
                val response = result.fold(
                    onSuccess = { weather ->
                        "Em Maputo, agora: ${weather.condition}, ${weather.temperature}. " +
                            "Sensação térmica de ${weather.apparentTemperature}, humidade ${weather.humidity}, " +
                            "vento a ${weather.wind}. Probabilidade máxima de chuva hoje: ${weather.rainChance}."
                    },
                    onFailure = { error ->
                        "Não consegui consultar a meteorologia. ${error.message?.take(120) ?: "Verifica a Internet."}"
                    }
                )
                JarvisHistory.add(applicationContext, rawCommand, response)
                speak(response)
            }
            return true
        }

        return false
    }

    /** True only when Android confirms a validated Internet connection. */
    private fun hasValidatedInternet(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Local fallback when no usable Internet or the online server is unavailable. */
    private fun offlineFallback(message: String): String {
        return "Estou em modo offline. Ainda consigo executar comandos disponíveis neste telemóvel, " +
            "mas para responder a perguntas gerais e consultar informações atuais preciso de Internet. " +
            "Quando a ligação voltar, passo automaticamente para o modo online."
    }

    /** Sends only recognized text to the existing Render API; microphone audio stays on-device. */
    private fun askOnlineBrain(message: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(BRAIN_CHAT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30000
                readTimeout = 60000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            val payload = JSONObject()
                .put("message", message)
                .put("history", org.json.JSONArray())
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val data = JSONObject(responseText.ifBlank { "{}" })
            if (status in 200..299) data.optString("reply").takeIf { it.isNotBlank() } else null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun createRecorder(): AudioRecord {
        val audio = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize)
        check(audio.state == AudioRecord.STATE_INITIALIZED) { "Microfone não inicializado" }
        return audio
    }

    private fun rms(data: ByteArray, length: Int): Double {
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val value = ((data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xff)).toShort().toInt()
            sum += value.toDouble() * value
            samples++
            i += 2
        }
        return if (samples == 0) 0.0 else sqrt(sum / samples)
    }

    private fun releaseRecorder() {
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
    }

    private fun speak(text: String) {
        main.post {
            if (!running) return@post
            if (!ttsReady) {
                if (!ttsInitCompleted) {
                    pendingSpeech.add(text)
                    updateNotification("A inicializar o motor de voz Android…")
                } else {
                    pendingSpeech.clear()
                    updateNotification("Sem voz portuguesa no motor TTS — reconhecimento continua ativo")
                    if (nextMode == MODE_COMMAND) beginCommandCapture() else beginWakeListening()
                }
                return@post
            }
            if (ttsSpeaking) {
                pendingSpeech.add(text)
                return@post
            }

            val parameters = android.os.Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            ttsSpeaking = true
            val result = try {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, parameters, "jarvis-${System.nanoTime()}")
                    ?: TextToSpeech.ERROR
            } catch (_: Exception) { TextToSpeech.ERROR }

            if (result == TextToSpeech.ERROR) {
                Log.e(TAG, "TextToSpeech.speak returned ERROR")
                ttsSpeaking = false
                ttsReady = false
                pendingSpeech.clear()
                updateNotification("Motor TTS recusou o áudio — verifica os dados de voz portuguesa.")
                if (nextMode == MODE_COMMAND) beginCommandCapture() else beginWakeListening()
            } else {
                speechWatchdog?.let { main.removeCallbacks(it) }
                val watchdog = Runnable {
                    if (running && ttsSpeaking) {
                        Log.e(TAG, "TTS completion callback timed out; recovering voice loop")
                        tts?.stop()
                        ttsSpeaking = false
                        speechWatchdog = null
                        updateNotification("Sem confirmação de conclusão do áudio. A recuperar a escuta…")
                        finishSpeechAndContinue()
                    }
                }
                speechWatchdog = watchdog
                main.postDelayed(watchdog, maxOf(15000L, (text.length * 110L).coerceAtMost(60000L)))
            }
        }
    }

    /** Called on the main thread after every successful or failed utterance. */
    private fun finishSpeechAndContinue() {
        ttsSpeaking = false
        if (!running) return
        val nextMessage = pendingSpeech.poll()
        if (nextMessage != null) {
            speak(nextMessage)
        } else if (nextMode == MODE_COMMAND) {
            beginCommandCapture()
        } else {
            beginWakeListening()
        }
    }

    private fun createNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.voice_channel_name), NotificationManager.IMPORTANCE_LOW))
        val openApp = android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS GPT")
            .setContentText("Serviço de voz preparado")
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun updateNotification(text: String) {
        getSharedPreferences("jarvis_voice", MODE_PRIVATE).edit().putString("status", text).apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, text))
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS GPT")
            .setContentText(text.take(90))
            .setOngoing(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacks(ttsInitTimeout)
        speechWatchdog?.let { main.removeCallbacks(it) }
        speechWatchdog = null
        pendingSpeech.clear()
        ttsSpeaking = false
        releaseRecorder()
        worker.shutdownNow()
        try { model?.close() } catch (_: Exception) {}
        model = null
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "JARVIS_VOICE"
        const val ACTION_STATUS = "com.jarvisgpt.android.VOICE_STATUS"
        const val EXTRA_STATUS = "status"
        private const val CHANNEL = "jarvis_voice"
        private const val NOTIFICATION_ID = 701
        private const val TTS_INIT_TIMEOUT_MS = 8000L
        private const val MODE_WAKE = 0
        private const val MODE_COMMAND = 1
        private const val MODEL_DIR = "vosk-model-small-pt-0.3"
        private const val MODEL_ASSET = "vosk-model-small-pt-0.3.zip"
        private const val BRAIN_CHAT_URL = "https://jarvis-ai-lfc.onrender.com/api/chat"
    }
}
