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
import android.os.SystemClock
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
class JarvisVoiceService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var ttsReady = false
    @Volatile private var wakeListening = false
    private var pendingSpeech: String? = null
    private var tts: TextToSpeech? = null
    private var model: Model? = null
    private var recorder: AudioRecord? = null
    private var nextMode = MODE_WAKE
    private val sampleRate = 16000
    private val bufferSize by lazy { maxOf(AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096) }
    private val router by lazy { DeviceCommandRouter(applicationContext) }

    @Volatile private var ttsInitializing = false
    private var ttsInitAttempt = 0
    private var ttsGeneration = 0
    private var lastTtsRetry = 0L
    @Volatile private var lastUtteranceId: String? = null
    private var watchdog: Runnable? = null
    @Volatile private var micRetries = 0
    @Volatile private var voiceFault: String? = null
    @Volatile private var currentState = STATE_OFF
    private val ttsFallbackEngines = listOf("com.google.android.tts")

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            main.post { setState(STATE_SPEAKING) }
        }

        override fun onDone(utteranceId: String?) {
            main.post { onUtteranceFinished(utteranceId) }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            main.post { onUtteranceError(utteranceId, TextToSpeech.ERROR) }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            main.post { onUtteranceError(utteranceId, errorCode) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotification()
        setState(STATE_OFF)
        initTts(null)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            setState(STATE_PREPARING)
            updateNotification("A preparar reconhecimento offline…")
            worker.execute {
                try {
                    val directory = ensurePortugueseModel()
                    if (!running) return@execute
                    Log.i(TAG, "Modelo Vosk em ${directory.absolutePath}")
                    model = Model(directory.absolutePath)
                    main.post { onModelReady() }
                } catch (error: Throwable) {
                    Log.e(TAG, "Falha ao preparar o modelo Vosk", error)
                    val detail = error.message?.take(100) ?: error.javaClass.simpleName
                    setState(STATE_ERROR)
                    updateNotification("Falha ao preparar voz: $detail")
                    speak("Falha ao preparar a voz offline. $detail")
                }
            }
        }
        return START_STICKY
    }

    /** Corre sempre na thread principal, tal como o callback do TTS, por isso nao ha corridas. */
    private fun onModelReady() {
        if (!running) return
        Log.i(TAG, "Modelo pronto. TTS pronto=$ttsReady, a iniciar=$ttsInitializing")
        updateNotification("Reconhecimento ativo — diz «Jarvis»")
        val greeting = "JARVIS pronto. Estou a ouvir."
        when {
            ttsReady -> {
                nextMode = MODE_WAKE
                speak(greeting)
            }
            ttsInitializing -> pendingSpeech = greeting
            else -> beginWakeListening()
        }
    }

    private fun initTts(engineName: String?) {
        ttsReady = false
        ttsInitializing = true
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
        val generation = ++ttsGeneration
        val listener = TextToSpeech.OnInitListener { status ->
            main.post { if (generation == ttsGeneration) handleTtsInit(status) }
        }
        Log.i(TAG, "A iniciar TTS (motor=${engineName ?: "predefinido"})")
        try {
            tts = if (engineName == null) TextToSpeech(this, listener) else TextToSpeech(this, listener, engineName)
        } catch (error: Throwable) {
            Log.e(TAG, "TextToSpeech() lancou excecao", error)
            ttsInitializing = false
            onTtsFailed("Não foi possível criar o motor de voz")
        }
    }

    private fun handleTtsInit(status: Int) {
        ttsInitializing = false
        val engine = tts
        if (status != TextToSpeech.SUCCESS || engine == null) {
            onTtsFailed("O motor de voz do telemóvel não iniciou (código $status)")
            return
        }
        val language = pickLanguage(engine)
        if (language == null) {
            onTtsFailed("Sem voz portuguesa instalada no telemóvel")
            return
        }
        try {
            engine.setSpeechRate(0.95f)
            engine.setPitch(0.9f)
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        } catch (error: Throwable) {
            Log.w(TAG, "Nao foi possivel ajustar a voz", error)
        }
        engine.setOnUtteranceProgressListener(progressListener)
        ttsReady = true
        voiceFault = null
        Log.i(TAG, "TTS pronto: motor=${engine.defaultEngine} idioma=${language.toLanguageTag()}")
        if (language.language != "pt") {
            updateNotification("A falar com a voz ${language.displayName}. Instala a voz portuguesa nas definições do telemóvel.")
        }
        val pending = pendingSpeech
        if (pending != null) {
            pendingSpeech = null
            speak(pending)
        }
    }

    private fun pickLanguage(engine: TextToSpeech): Locale? {
        val candidates = listOf(
            Locale.forLanguageTag("pt-PT"),
            Locale.forLanguageTag("pt-BR"),
            Locale.forLanguageTag("pt"),
            Locale.getDefault()
        ).distinct()
        for (candidate in candidates) {
            val code = try { engine.setLanguage(candidate) } catch (_: Throwable) { TextToSpeech.ERROR }
            Log.i(TAG, "setLanguage(${candidate.toLanguageTag()}) = $code")
            if (code >= TextToSpeech.LANG_AVAILABLE) return candidate
        }
        return null
    }

    private fun onTtsFailed(reason: String) {
        ttsReady = false
        Log.w(TAG, "TTS falhou: $reason (tentativa $ttsInitAttempt)")
        if (ttsInitAttempt < ttsFallbackEngines.size) {
            val next = ttsFallbackEngines[ttsInitAttempt]
            ttsInitAttempt += 1
            initTts(next)
            return
        }
        voiceFault = "$reason. O reconhecimento continua ativo. Toca em «Testar voz» na app."
        pendingSpeech = null
        resumeListening()
    }

    private fun resumeListening() {
        if (!running || model == null) return
        if (nextMode == MODE_COMMAND) beginCommandCapture() else beginWakeListening()
    }

    private fun onUtteranceFinished(utteranceId: String?) {
        val last = lastUtteranceId
        if (utteranceId != null && last != null && utteranceId != last) return
        cancelWatchdog()
        resumeListening()
    }

    private fun onUtteranceError(utteranceId: String?, errorCode: Int) {
        Log.w(TAG, "Erro de TTS $errorCode (id=$utteranceId)")
        cancelWatchdog()
        if (errorCode == TextToSpeech.ERROR_SERVICE || errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET) {
            ttsReady = false
        }
        setState(STATE_ERROR)
        updateNotification("Erro de áudio TTS ($errorCode). Toca em «Testar voz» na app.")
        resumeListening()
    }

    private fun armWatchdog(length: Int) {
        cancelWatchdog()
        val timeout = 8000L + length * 110L
        val task = Runnable {
            Log.w(TAG, "Watchdog do TTS: sem onDone apos ${timeout}ms")
            watchdog = null
            try { tts?.stop() } catch (_: Exception) {}
            resumeListening()
        }
        watchdog = task
        main.postDelayed(task, timeout)
    }

    private fun cancelWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
    }

    private fun setState(state: String) {
        currentState = state
        getSharedPreferences("jarvis_voice", MODE_PRIVATE).edit().putString("state", state).apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATE, state))
    }

    private fun publishReply(text: String) {
        getSharedPreferences("jarvis_voice", MODE_PRIVATE).edit().putString("last_reply", text).apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_REPLY, text))
    }

    private fun speak(text: String, isReply: Boolean = false) {
        main.post { speakOnMain(text, isReply) }
    }

    private fun speakOnMain(text: String, isReply: Boolean) {
        if (!running && model == null && tts == null) return
        updateNotification(if (isReply) "A falar…" else text)
        if (isReply) publishReply(text)
        val spoken = SpeechText.clean(text)
        if (spoken.isEmpty()) {
            resumeListening()
            return
        }
        if (!ttsReady) {
            if (ttsInitializing) {
                pendingSpeech = text
                return
            }
            retryTtsOrContinue(text)
            return
        }
        val engine = tts
        val chunks = SpeechText.chunks(spoken)
        setState(STATE_SPEAKING)
        var failed = false
        chunks.forEachIndexed { index, chunk ->
            val id = "jarvis-${System.nanoTime()}-$index"
            if (index == chunks.lastIndex) lastUtteranceId = id
            val queue = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val params = android.os.Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val code = try {
                engine?.speak(chunk, queue, params, id) ?: TextToSpeech.ERROR
            } catch (error: Throwable) {
                Log.e(TAG, "speak() lancou excecao", error)
                TextToSpeech.ERROR
            }
            if (code == TextToSpeech.ERROR) failed = true
        }
        if (failed) {
            Log.w(TAG, "speak() devolveu ERROR")
            ttsReady = false
            retryTtsOrContinue(text)
            return
        }
        armWatchdog(spoken.length)
    }

    /** Tenta reiniciar o motor de voz (no maximo uma vez a cada 20 s) e so depois desiste. */
    private fun retryTtsOrContinue(text: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTtsRetry > 20_000L) {
            lastTtsRetry = now
            ttsInitAttempt = 0
            pendingSpeech = text
            initTts(null)
        } else {
            Log.w(TAG, "TTS indisponivel; a continuar sem voz")
            setState(STATE_ERROR)
            updateNotification("Sem voz neste momento. Toca em «Testar voz» na app.")
            resumeListening()
        }
    }

    private fun ensurePortugueseModel(): File {
        val target = File(filesDir, MODEL_DIR)
        if (File(target, "final.mdl").exists()) return target
        val staging = File(filesDir, "$MODEL_DIR-installing")
        staging.deleteRecursively()
        val root = staging.canonicalFile
        staging.mkdirs()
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
        val fault = voiceFault
        if (fault != null) {
            setState(STATE_ERROR)
            updateNotification(fault)
        } else {
            setState(STATE_WAKE)
            updateNotification("Reconhecimento ativo — diz «Jarvis»")
        }
        worker.execute {
            var wakeRecognizer: Recognizer? = null
            try {
                val activeWakeRecognizer = Recognizer(model, sampleRate.toFloat(), "[\"jarvis\", \"ola jarvis\", \"olá jarvis\"]")
                wakeRecognizer = activeWakeRecognizer
                val audio = createRecorder()
                recorder = audio
                audio.startRecording()
                check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "O microfone não começou a gravar" }
                micRetries = 0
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
            } catch (error: Throwable) {
                Log.e(TAG, "Falha no microfone", error)
                if (running) {
                    setState(STATE_ERROR)
                    updateNotification("Falha no microfone: ${error.message?.take(70) ?: error.javaClass.simpleName}")
                    if (micRetries < 5) {
                        micRetries += 1
                        main.postDelayed({ beginWakeListening() }, 3000L)
                    }
                }
            } finally {
                try { wakeRecognizer?.close() } catch (_: Exception) {}
                releaseRecorder()
                wakeListening = false
            }
        }
    }

    private fun beginCommandCapture() {
        if (!running || model == null) return
        setState(STATE_LISTENING)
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
                    if (count <= 0) continue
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
            } catch (error: Throwable) {
                Log.e(TAG, "Falha ao captar comando", error)
                updateNotification("Falha ao captar comando: ${error.message?.take(70) ?: error.javaClass.simpleName}")
                command = ""
            } finally {
                try { recognizer?.close() } catch (_: Exception) {}
                releaseRecorder()
            }
            if (!running) return@execute
            setState(STATE_THINKING)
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
                speak(response, true)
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
                speak(response, true)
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
                speak(response, true)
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

    private fun buildNotification(text: String): Notification {
        val openApp = android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_jarvis)
            .setColor(0xFF38E8F5.toInt())
            .setContentTitle("JARVIS GPT")
            .setContentText(text.take(90))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(300)))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.voice_channel_name), NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIFICATION_ID, buildNotification("Serviço de voz preparado"))
    }

    private fun updateNotification(text: String) {
        getSharedPreferences("jarvis_voice", MODE_PRIVATE).edit().putString("status", text).apply()
        sendBroadcast(
            Intent(ACTION_STATUS).setPackage(packageName)
                .putExtra(EXTRA_STATUS, text)
                .putExtra(EXTRA_STATE, currentState)
        )
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
        } catch (error: Throwable) {
            Log.w(TAG, "Nao foi possivel atualizar a notificacao", error)
        }
    }

    override fun onDestroy() {
        running = false
        ttsGeneration += 1
        cancelWatchdog()
        main.removeCallbacksAndMessages(null)
        releaseRecorder()
        worker.shutdownNow()
        try { model?.close() } catch (_: Exception) {}
        model = null
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        setState(STATE_OFF)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STATUS = "com.jarvisgpt.android.VOICE_STATUS"
        const val EXTRA_STATUS = "status"
        const val EXTRA_STATE = "state"
        const val EXTRA_REPLY = "reply"
        const val STATE_OFF = "off"
        const val STATE_PREPARING = "preparing"
        const val STATE_WAKE = "wake"
        const val STATE_LISTENING = "listening"
        const val STATE_THINKING = "thinking"
        const val STATE_SPEAKING = "speaking"
        const val STATE_ERROR = "error"
        private const val TAG = "JarvisVoice"
        private const val CHANNEL = "jarvis_voice"
        private const val NOTIFICATION_ID = 701
        private const val MODE_WAKE = 0
        private const val MODE_COMMAND = 1
        private const val MODEL_DIR = "vosk-model-small-pt-0.3"
        private const val MODEL_ASSET = "vosk-model-small-pt-0.3.zip"
        private const val BRAIN_CHAT_URL = "https://jarvis-ai-lfc.onrender.com/api/chat"
    }
}
