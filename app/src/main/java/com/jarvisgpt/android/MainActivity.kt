package com.jarvisgpt.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.jarvisgpt.android.voice.JarvisVoiceService

class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceService() else show("A permissão do microfone é obrigatória para mãos-livres.")
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceServiceWithNotifications()
        else {
            show("Sem permissão da câmara, a lanterna não poderá ser controlada. A voz continuará disponível.")
            startVoiceServiceWithNotifications()
        }
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { startAfterNotificationPermission() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply {
            text = "JARVIS GPT\nAssistente pessoal mãos-livres"
            textSize = 20f
            setPadding(24, 36, 24, 24)
        }
        val start = Button(this).apply {
            text = "Ativar JARVIS mãos-livres"
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else startVoiceService()
            }
        }
        val stop = Button(this).apply {
            text = "Desativar escuta"
            setOnClickListener {
                stopService(Intent(this@MainActivity, JarvisVoiceService::class.java))
                show("Escuta desligada.")
            }
        }
        val access = Button(this).apply {
            text = "Configurar acessibilidade"
            setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(status); addView(start); addView(stop); addView(access)
        })
    }

    private fun startVoiceService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        startVoiceServiceWithNotifications()
    }

    private fun startVoiceServiceWithNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startAfterNotificationPermission()
    }

    private fun startAfterNotificationPermission() {
        ContextCompat.startForegroundService(this, Intent(this, JarvisVoiceService::class.java))
        show("JARVIS ativo. Diz «Jarvis, ligar lanterna» ou «Jarvis, desligar lanterna».")
    }

    private fun show(message: String) { status.text = "JARVIS GPT\n$message" }
}