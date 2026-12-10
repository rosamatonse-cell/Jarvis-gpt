package com.jarvisgpt.android

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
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

class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var orb: JarvisOrbView
    private var listening = false
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) requestCamera() else showStatus("Permissão do microfone recusada.") }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> startVoice(); if (!ok) showStatus("Voz ativa. Autoriza a câmara quando quiseres usar a lanterna ou HOME GUARD.") }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) showMyLocation()
        else showStatus("Localização não autorizada.")
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { launchVoice() }

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); window.statusBarColor = android.graphics.Color.rgb(5,12,22); window.navigationBarColor = android.graphics.Color.rgb(5,12,22); dashboard() }

    private fun dashboard() {
        val page = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(22),dp(20),dp(22),dp(26)); background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xFF050C16.toInt(),0xFF0B2030.toInt(),0xFF050C16.toInt())) }
        val scroll=ScrollView(this).apply { addView(page) }
        page.addView(text("JARVIS GPT",13f,0xFF62E0E2.toInt(),true))
        page.addView(text("O teu assistente pessoal",23f,-1,true))
        page.addView(text("Criado por Liedson Frank Cuna",12f,0xFF8FA8B9.toInt(),false))
        orb=JarvisOrbView(this).apply { layoutParams=LinearLayout.LayoutParams(dp(230),dp(230)).apply { gravity=Gravity.CENTER_HORIZONTAL; topMargin=dp(18); bottomMargin=dp(8) } }; page.addView(orb)
        status=text("PRONTO PARA OUVIR",13f,0xFF76E5E5.toInt(),true).apply { gravity=Gravity.CENTER; setPadding(0,dp(5),0,dp(12)) }; page.addView(status)
        page.addView(text("Diz «Jarvis» e depois o teu comando quando a notificação indicar que está ativo.",14f,0xFFD4E1EA.toInt(),false).apply { gravity=Gravity.CENTER; setPadding(0,0,0,dp(16)) })
        page.addView(button("ATIVAR MODO MÃOS-LIVRES",true){activateVoice()},full())
        page.addView(button("DESATIVAR ESCUTA",false){stopVoice()},full().apply{topMargin=dp(9)})
        page.addView(section("INTELIGÊNCIA PESSOAL"))
        page.addView(button("Consultar a minha localização",false){requestMyLocation()},full())
        page.addView(text("A posição só é consultada quando pedes. Sem rastreamento em segundo plano.",12f,0xFF8098A9.toInt(),false).apply{setPadding(0,dp(8),0,dp(4))})
        page.addView(section("COMANDOS RÁPIDOS"))
        val torch=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        torch.addView(button("Ligar lanterna",false){runTorch(true)},LinearLayout.LayoutParams(0,dp(52),1f).apply{marginEnd=dp(5)})
        torch.addView(button("Desligar lanterna",false){runTorch(false)},LinearLayout.LayoutParams(0,dp(52),1f).apply{marginStart=dp(5)}); page.addView(torch)
        page.addView(section("CENTRO DE CONTROLO"))
        val controls=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        controls.addView(button("Histórico",false){showHistory()},LinearLayout.LayoutParams(0,dp(52),1f).apply{marginEnd=dp(5)})
        controls.addView(button("Definições",false){showSettings()},LinearLayout.LayoutParams(0,dp(52),1f).apply{marginStart=dp(5)}); page.addView(controls)
        page.addView(text("O microfone só fica ativo enquanto o serviço de voz está ligado.",12f,0xFF8098A9.toInt(),false).apply{setPadding(0,dp(20),0,0)})
        setContentView(scroll)
    }

    private fun requestMyLocation() {
        val fine=ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        val coarse=ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
        if(fine||coarse) showMyLocation() else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    private fun showMyLocation() {
        val result=PersonalLocation.readLastKnown(this)
        if(result==null){ AlertDialog.Builder(this).setTitle("Localização indisponível").setMessage("Ativa a localização do Android e tenta novamente num local com sinal GPS ou rede.").setPositiveButton("Abrir definições"){_,_->startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))}.setNegativeButton("Fechar",null).show(); return }
        AlertDialog.Builder(this).setTitle("A tua localização").setMessage(result).setPositiveButton("Fechar",null).show(); showStatus("LOCALIZAÇÃO CONSULTADA")
    }
    private fun activateVoice(){if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)micPermission.launch(Manifest.permission.RECORD_AUDIO) else requestCamera()}
    private fun requestCamera(){if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)cameraPermission.launch(Manifest.permission.CAMERA) else startVoice()}
    private fun startVoice(){if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else launchVoice()}
    private fun launchVoice(){ContextCompat.startForegroundService(this,Intent(this,JarvisVoiceService::class.java));listening=true;orb.setActive(false);showStatus("A PREPARAR VOZ OFFLINE… AGUARDA")}
    private fun stopVoice(){stopService(Intent(this,JarvisVoiceService::class.java));listening=false;orb.setActive(false);showStatus("ESCUTA DESLIGADA")}
    private fun runTorch(on:Boolean){if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){cameraPermission.launch(Manifest.permission.CAMERA);return};showStatus(DeviceCommandRouter(this).executeVoiceCommand(if(on)"Jarvis ligar lanterna" else "Jarvis desligar lanterna").uppercase())}
    private fun showHistory(){val content=TextView(this).apply{text=JarvisHistory.format(this@MainActivity);textSize=14f;setTextColor(0xFFE4F5F7.toInt());setPadding(dp(20),dp(12),dp(20),dp(12))};val scroll=ScrollView(this).apply{addView(content)};AlertDialog.Builder(this).setTitle("Histórico de comandos").setView(scroll).setNeutralButton("Apagar histórico"){_,_->AlertDialog.Builder(this).setTitle("Apagar histórico?").setMessage("Esta ação apaga os comandos guardados apenas neste telemóvel.").setNegativeButton("Cancelar",null).setPositiveButton("Apagar"){_,_->JarvisHistory.clear(this);showHistory()}.show()}.setPositiveButton("Fechar",null).show()}
    private fun showSettings(){val mode=if(listening)"ativo" else "desligado";AlertDialog.Builder(this).setTitle("Definições do JARVIS").setMessage("Modo de voz: "+mode+"\nIdioma: Português\nReconhecimento: Vosk offline\nCérebro online: servidor Render\nLocalização: apenas quando solicitada\n\nPara parar o microfone, toca em Desativar escuta.").setPositiveButton("Fechar",null).show()}
    private fun showStatus(value:String){status.text=value}
    private fun text(value:String,size:Float,color:Int,bold:Boolean)=TextView(this).apply{text=value;textSize=size;setTextColor(color);if(bold)setTypeface(typeface,android.graphics.Typeface.BOLD)}
    private fun section(value:String)=text(value,12f,0xFF65D9DD.toInt(),true).apply{setPadding(0,dp(24),0,dp(9))}
    private fun button(value:String,primary:Boolean,action:()->Unit)=Button(this).apply{text=value;isAllCaps=false;textSize=13f;setTextColor(if(primary)0xFF04151D.toInt() else 0xFFE4F5F7.toInt());background=GradientDrawable().apply{cornerRadius=dp(16).toFloat();setColor(if(primary)0xFF62E0E2.toInt() else 0xFF142C3C.toInt());if(!primary)setStroke(dp(1),0xFF285365.toInt())};setOnClickListener{action()}}
    private fun full()=LinearLayout.LayoutParams(-1,dp(54))
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
}
private class JarvisOrbView(context:android.content.Context):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private var phase=0f;private var active=false
    private val animator=ValueAnimator.ofFloat(0f,1f).apply{duration=2400;repeatCount=ValueAnimator.INFINITE;interpolator=AccelerateDecelerateInterpolator();addUpdateListener{phase=it.animatedValue as Float;invalidate()}}
    init{animator.start()}
    fun setActive(value:Boolean){active=value;invalidate()}
    override fun onDraw(canvas:Canvas){super.onDraw(canvas);val cx=width/2f;val cy=height/2f;val radius=width*.34f*(.94f+.06f*kotlin.math.sin(phase*Math.PI*2).toFloat());paint.shader=RadialGradient(cx,cy,radius*1.55f,intArrayOf(0x8862E0E2.toInt(),0x3362E0E2,0x0062E0E2),null,Shader.TileMode.CLAMP);canvas.drawCircle(cx,cy,radius*1.55f,paint);paint.shader=null;paint.color=if(active)0xFF1B7887.toInt() else 0xFF17485B.toInt();canvas.drawCircle(cx,cy,radius,paint);paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(2);paint.color=0xFF70F2EF.toInt();canvas.drawCircle(cx,cy,radius,paint);paint.style=Paint.Style.FILL;paint.color=0xFFB7FFFF.toInt();val eyeY=cy-radius*.12f;canvas.drawCircle(cx-radius*.32f,eyeY,radius*.075f,paint);canvas.drawCircle(cx+radius*.32f,eyeY,radius*.075f,paint);paint.color=0xFF8AF0EC.toInt();paint.strokeWidth=dp(3);paint.style=Paint.Style.STROKE;canvas.drawArc(android.graphics.RectF(cx-radius*.24f,cy+radius*.10f,cx+radius*.24f,cy+radius*.48f),20f,140f,false,paint);paint.style=Paint.Style.FILL;paint.textAlign=Paint.Align.CENTER;paint.textSize=dp(10);paint.color=0xFF9CEFED.toInt();canvas.drawText(if(active)"A OUVIR" else "JARVIS",cx,cy+radius*1.48f,paint)}
    private fun dp(v:Int)=v*resources.displayMetrics.density
}