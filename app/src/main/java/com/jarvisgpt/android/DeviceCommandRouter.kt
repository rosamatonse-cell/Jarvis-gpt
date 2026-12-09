package com.jarvisgpt.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.text.Normalizer
import java.util.Locale

class DeviceCommandRouter(context: Context) {
    private val appContext = context.applicationContext

    fun executeVoiceCommand(raw: String): String {
        val command = normalize(raw)
        val response = try {
            when {
                command == "whatsapp" || command.contains("abrir whatsapp") -> launch("com.whatsapp", "A abrir WhatsApp.")
                command == "youtube" || command.contains("abrir youtube") -> launch("com.google.android.youtube", "A abrir YouTube.")
                command == "chrome" || command.contains("abrir chrome") -> launch("com.android.chrome", "A abrir Chrome.")
                command.contains("abrir wifi") || command.contains("abrir wi fi") -> openSettings(Settings.ACTION_WIFI_SETTINGS, "A abrir as definições de Wi-Fi.")
                command.contains("abrir bluetooth") -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "A abrir as definições de Bluetooth.")
                command.contains("abrir configuracoes") || command.contains("abrir definicoes") -> openSettings(Settings.ACTION_SETTINGS, "A abrir as definições.")
                command.contains("abrir camera") || command.contains("abrir camara") -> {
                    openIntent(Intent("android.media.action.IMAGE_CAPTURE"))
                    "A abrir a câmara."
                }
                command.contains("ligar lanterna") || command.contains("acender lanterna") || command.contains("ativar lanterna") -> setTorch(true)
                command.contains("desligar lanterna") || command.contains("apagar lanterna") || command.contains("desativar lanterna") -> setTorch(false)
                command.contains("desligar celular") || command.contains("desligar telemovel") || command.contains("desligar telefone") ->
                    "Não posso desligar completamente o telemóvel: o Android não permite que uma aplicação normal faça isso. Posso apenas bloquear o ecrã com a permissão adequada."
                command.contains("ligar celular") || command.contains("ligar telemovel") || command.contains("ligar telefone") ->
                    "Se o telemóvel estiver totalmente desligado, nenhuma aplicação pode ligá-lo por voz. Usa o botão físico de energia."
                command.contains("aumentar volume") -> {
                    audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    "Volume aumentado."
                }
                command.contains("diminuir volume") || command.contains("baixar volume") -> {
                    audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    "Volume reduzido."
                }
                command.startsWith("ligar para ") || command.startsWith("telefonar para ") -> {
                    val number = command.substringAfter(" para ").filter { it.isDigit() || it == '+' }
                    if (number.isBlank()) "Diz o número depois de ligar para."
                    else {
                        openIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
                        "Abri o marcador. Confirma a chamada no telemóvel."
                    }
                }
                command.startsWith("escrever sms para ") || command.startsWith("enviar sms para ") -> {
                    val number = command.substringAfter(" para ").filter { it.isDigit() || it == '+' }
                    if (number.isBlank()) "Diz o número para abrir as mensagens."
                    else {
                        openIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")))
                        "Abri as mensagens. Revê o texto e envia manualmente."
                    }
                }
                command.contains("abrir localizacao") -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, "A abrir as definições de localização.")
                else -> "Ainda não reconheço esse comando."
            }
        } catch (_: SecurityException) {
            "O Android bloqueou esta ação. Confirma a permissão da câmara para controlar a lanterna."
        } catch (_: Exception) {
            "Não consegui executar esse comando. Verifica as permissões do Android."
        }
        if (!response.startsWith("Ainda não reconheço")) JarvisHistory.add(appContext, raw, response)
        return response
    }

    private fun launch(packageName: String, message: String): String {
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "Essa aplicação não está instalada."
        openIntent(intent)
        return message
    }

    private fun openSettings(action: String, message: String): String {
        openIntent(Intent(action))
        return message
    }

    private fun openIntent(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
    }

    private fun setTorch(on: Boolean): String {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return "Preciso da permissão da câmara para ligar ou desligar a lanterna. Abre o JARVIS e autoriza a câmara."
        }
        val manager = appContext.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Lanterna indisponível neste aparelho."
        manager.setTorchMode(id, on)
        return if (on) "Lanterna ligada." else "Lanterna desligada."
    }

    private fun audio() = appContext.getSystemService(AudioManager::class.java)

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace("\\p{Mn}+".toRegex(), "")
            .replace(Regex("[^a-z0-9+ ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}