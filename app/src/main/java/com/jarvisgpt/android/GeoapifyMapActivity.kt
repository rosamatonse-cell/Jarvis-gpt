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
            <style>
              html,body,#map{height:100%;width:100%;margin:0;background:#071522}
              .leaflet-control-attribution{font-size:9px}
              .leaflet-control-layers{font-size:13px}
              .map-status{position:absolute;z-index:1000;bottom:14px;left:10px;padding:8px 11px;
                border-radius:9px;background:rgba(5,12,22,.82);color:#e8ffff;font:12px sans-serif}
            </style>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script></head>
            <body><div id="map"></div><div class="map-status" id="mapStatus">MAPUTO • IMAGEM DE SATÉLITE</div>
            <script>
              const center=[-25.9692,32.5732];
              const map=L.map('map',{zoomControl:true}).setView(center,13);
              const satellite=L.tileLayer(
                'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
                {maxZoom:19, attribution:'Tiles © Esri — Sources: Esri, Maxar, Earthstar Geographics'}
              );
              const streets=L.tileLayer(
                'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',
                {maxZoom:19, attribution:'© OpenStreetMap contributors'}
              );
              satellite.addTo(map);
              L.control.layers({'Satélite':satellite,'Ruas e lugares':streets},null,{position:'topright'}).addTo(map);
              L.marker(center).addTo(map).bindPopup('Maputo • JARVIS').openPopup();
              L.control.scale({imperial:false}).addTo(map);
              let tileErrors=0;
              [satellite,streets].forEach(layer=>layer.on('tileerror',()=>{
                tileErrors++;
                if(tileErrors>=2) document.getElementById('mapStatus').textContent='IMAGENS INDISPONÍVEIS • VERIFICA A INTERNET';
              }));
              map.whenReady(()=>setTimeout(()=>{
                document.getElementById('mapStatus').textContent='MAPUTO • SATÉLITE | MUDA A CAMADA NO CANTO SUPERIOR';
              },900));
            </script></body></html>
        """.trimIndent()
        map.loadDataWithBaseURL("https://jarvis.local/", html, "text/html", "UTF-8", null)
    }
}
