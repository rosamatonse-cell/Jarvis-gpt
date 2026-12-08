package com.jarvisgpt.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.jarvisgpt.android.voice.JarvisVoiceService

class MainActivity : AppCompatActivity() {
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status.text = if (granted) "Microfone autorizado. Pode iniciar a escuta." else "O microfone é necessário para comandos por voz."
    }
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { text = "JARVIS GPT\nAssistente Android em desenvolvimento"; textSize = 20f; setPadding(32, 48, 32, 24) }
        val start = Button(this).apply {
            text = "Ativar escuta do JARVIS"
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, JarvisVoiceService::class.java))
                    status.text = "Serviço de voz solicitado. A deteção da palavra Jarvis será ligada após integrar o motor de áudio."
                }
            }
        }
        val accessibility = Button(this).apply {
            text = "Configurar controlo do ecrã"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(status); addView(start); addView(accessibility)
        }
        setContentView(layout)
    }
}
