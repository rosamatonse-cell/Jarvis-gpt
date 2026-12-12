package com.jarvisgpt.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.util.concurrent.Executors

/**
 * Camera analysis is user-initiated, visible on screen and limited to this Activity.
 * Frames are processed on-device by ML Kit; no camera stream is uploaded.
 */
class EarthVisionActivity : AppCompatActivity() {
    private lateinit var preview: PreviewView
    private lateinit var result: TextView
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }
    private var analyzing = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else {
            result.text = "Permissão da câmara recusada. A visão permanece desligada."
            Toast.makeText(this, "Autoriza a câmara nas definições para usar a visão.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(20, 24, 20, 20)
            setBackgroundColor(0xFF071521.toInt())
        }
        root.addView(TextView(this).apply {
            text = "JARVIS — VISÃO INTELIGENTE"
            textSize = 19f; setTextColor(0xFF72E8E8.toInt())
        })
        preview = PreviewView(this).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, 0, 1f)
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        root.addView(preview)
        result = TextView(this).apply {
            text = "A câmara só funciona enquanto esta página estiver aberta."
            textSize = 15f; setTextColor(-1); setPadding(0, 18, 0, 18)
        }
        root.addView(result)
        root.addView(android.widget.Button(this).apply {
            text = "FECHAR CÂMARA"
            setOnClickListener { finish() }
        })
        setContentView(root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else permission.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (isFinishing || isDestroyed) return@addListener
            val provider = providerFuture.get()
            val previewUseCase = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { proxy ->
                if (!analyzing && proxy.image != null) {
                    analyzing = true
                    val mediaImage = proxy.image
                    val input = InputImage.fromMediaImage(mediaImage!!, proxy.imageInfo.rotationDegrees)
                    labeler.process(input)
                        .addOnSuccessListener { labels ->
                            val summary = labels.take(4).joinToString("\n") {
                                "${it.text} — ${(it.confidence * 100).toInt()}%"
                            }.ifBlank { "Ainda não identifiquei objetos com confiança suficiente." }
                            runOnUiThread { if (!isFinishing) result.text = summary }
                        }
                        .addOnFailureListener { error ->
                            runOnUiThread { if (!isFinishing) result.text = "Falha na análise: ${error.localizedMessage}" }
                        }
                        .addOnCompleteListener {
                            analyzing = false
                            proxy.close()
                        }
                } else proxy.close()
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, previewUseCase, analysis)
                result.text = "Visão ativa. Análise local no dispositivo; não envia imagens."
            } catch (error: Exception) {
                result.text = "Não foi possível iniciar a câmara: ${error.localizedMessage}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        try { ProcessCameraProvider.getInstance(this).get().unbindAll() } catch (_: Exception) {}
        labeler.close()
        cameraExecutor.shutdown()
    }
}
