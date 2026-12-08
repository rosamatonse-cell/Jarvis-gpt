package com.jarvisgpt.android

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import java.text.Normalizer
import java.util.Locale

class DeviceCommandRouter(private val context: Context) {\n    private val appContext = context.applicationContext\n\n    fun executeVoiceCommand(command: String): String {\n        var response = "Ainda não reconheço esse comando."\n        val handled = execute(command) { response = it }\n        return if (handled) response else response\n    }
    fun execute(raw: String, report: (String) -> Unit): Boolean {
        val c = normalize(raw)
        return when {
            c.contains("abrir whatsapp") || c == "whatsapp" -> launch("com.whatsapp", "A abrir WhatsApp.", report)
            c.contains("abrir youtube") || c == "youtube" -> launch("com.google.android.youtube", "A abrir YouTube.", report)
            c.contains("abrir chrome") || c == "chrome" -> launch("com.android.chrome", "A abrir Chrome.", report)
            c.contains("abrir wifi") || c.contains("abrir wi fi") -> openSettings(Settings.ACTION_WIFI_SETTINGS, "A abrir as definições de Wi-Fi.", report)
            c.contains("abrir bluetooth") -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "A abrir as definições de Bluetooth.", report)
            c.contains("abrir configuracoes") || c.contains("abrir definicoes") -> openSettings(Settings.ACTION_SETTINGS, "A abrir as definições.", report)
            c.contains("abrir camera") || c.contains("abrir camara") -> {
                appContext.startActivity(Intent("android.media.action.IMAGE_CAPTURE").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); report("A abrir a câmara."); true
            }
            c.contains("ligar lanterna") || c.contains("acender lanterna") -> torch(true, report)
            c.contains("desligar lanterna") || c.contains("apagar lanterna") -> torch(false, report)
            c.contains("aumentar volume") -> { audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); report("Volume aumentado."); true }
            c.contains("diminuir volume") || c.contains("baixar volume") -> { audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); report("Volume reduzido."); true }
            c.startsWith("ligar para ") || c.startsWith("telefonar para ") -> {
                val number = c.substringAfter(" para ").filter { it.isDigit() || it == '+' }
                if (number.isBlank()) report("Diz o número depois de ligar para.")
                else { activity.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))); report("Abri o marcador. Confirma a chamada no telemóvel.") }
                true
            }
            c.startsWith("escrever sms para ") || c.startsWith("enviar sms para ") -> {
                val number = c.substringAfter(" para ").filter { it.isDigit() || it == '+' }
                if (number.isBlank()) report("Diz o número para abrir as mensagens.")
                else { activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number"))); report("Abri as mensagens. Revê e envia manualmente.") }
                true
            }
            c.contains("abrir localizacao") -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, "A abrir as definições de localização.", report)
            else -> false
        }
    }

    private fun openSettings(action: String, message: String, report: (String) -> Unit): Boolean {
        activity.startActivity(Intent(action)); report(message); return true
    }

    private fun launch(pkg: String, message: String, report: (String) -> Unit): Boolean {
        val intent = appContext.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) report("Essa aplicação não está instalada.")
        else { activity.startActivity(intent); report(message) }
        return true
    }

    private fun torch(on: Boolean, report: (String) -> Unit): Boolean {
        return try {
            val manager = appContext.getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (id == null) report("Lanterna indisponível neste aparelho.")
            else { manager.setTorchMode(id, on); report(if (on) "Lanterna ligada." else "Lanterna desligada.") }
            true
        } catch (_: Exception) { report("Não consegui controlar a lanterna. Verifica a permissão da câmara."); true }
    }

    private fun audio() = activity.getSystemService(AudioManager::class.java)

    private fun normalize(value: String): String {
        val d = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return d.replace("\\p{Mn}+".toRegex(), "").replace(Regex("[^a-z0-9+ ]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}