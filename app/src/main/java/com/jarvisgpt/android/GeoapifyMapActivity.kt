package com.jarvisgpt.android

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Interactive Geoapify map centered on Maputo.
 * Geoapify client keys are visible to app users; restrict this key in the
 * Geoapify dashboard to the Map Tiles API and monitor its daily quota.
 */
class GeoapifyMapActivity : AppCompatActivity() {
    private val geoapifyKey = "802a9fcabd954506aaea986486929c35"
    private lateinit var status: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 12, 22)
        window.navigationBarColor = Color.rgb(5, 12, 22)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(5, 12, 22)) }
        val map = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    status.text = "MAPA GEOAPIFY • MAPUTO"
                }
                override fun onReceivedError(
                    view: WebView?, request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) status.text = "Não foi possível carregar o mapa. Verifica a Internet."
                }
            }
        }
        root.addView(map, FrameLayout.LayoutParams(-1, -1))
        status = TextView(this).apply {
            text = "A CARREGAR MAPA…"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC071522.toInt())
            setPadding(24, 14, 24, 14)
        }
        root.addView(status, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.TOP))
        setContentView(root)

        val html = """
            <!doctype html>
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
            <style>html,body,#map{height:100%;width:100%;margin:0;background:#071522}
            .leaflet-control-attribution{font-size:10px}</style>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script></head>
            <body><div id="map"></div><script>
            const map=L.map('map').setView([-25.9692,32.5732],12);
            L.tileLayer('https://maps.geoapify.com/v1/tile/osm-bright/{z}/{x}/{y}.png?apiKey=$geoapifyKey',{
              maxZoom:20, attribution:'© Geoapify | © OpenStreetMap contributors'
            }).addTo(map);
            L.marker([-25.9692,32.5732]).addTo(map).bindPopup('Maputo • JARVIS').openPopup();
            L.control.scale({imperial:false}).addTo(map);
            </script></body></html>
        """.trimIndent()
        map.loadDataWithBaseURL("https://jarvis.local/", html, "text/html", "UTF-8", null)
    }
}
