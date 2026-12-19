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
 * Interactive Maputo map with street and satellite imagery layers.
 * Tile providers and attribution are shown in the map controls.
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
                    status.text = "MAPUTO • MAPA E SATÉLITE"
                }
                override fun onReceivedError(
                    view: WebView?, request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        status.text = "MAPA INDISPONÍVEL • VERIFICA A INTERNET"
                    }
                }
            }
        }
        root.addView(map, FrameLayout.LayoutParams(-1, -1))
        status = TextView(this).apply {
            text = "A CARREGAR MAPA DE MAPUTO…"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC071522.toInt())
            setPadding(24, 14, 24, 14)
        }
        root.addView(status, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.TOP))
        setContentView(root)

        val html = """
            <!doctype html>
            <html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
            <style>
              html,body,#map{height:100%;width:100%;margin:0;background:#071522}
              .leaflet-control-attribution{font-size:10px}
              .map-title{background:rgba(5,18,30,.88);color:#8ff7f1;padding:8px 12px;
                border:1px solid #367b85;border-radius:10px;font:600 13px sans-serif}
              .leaflet-control-layers{font:13px sans-serif}
            </style>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
            </head><body><div id="map"></div><script>
              const center=[-25.9692,32.5732];
              const map=L.map('map',{zoomControl:true}).setView(center,12);

              const streets=L.tileLayer(
                'https://maps.geoapify.com/v1/tile/osm-bright/{z}/{x}/{y}.png?apiKey=$geoapifyKey',
                {maxZoom:20, attribution:'© Geoapify | © OpenStreetMap'}
              );
              const satellite=L.tileLayer(
                'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
                {maxZoom:19, attribution:'Tiles © Esri'}
              );
              const labels=L.tileLayer(
                'https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}',
                {maxZoom:19, attribution:'Labels © Esri'}
              );
              streets.addTo(map);
              const satelliteHybrid=L.layerGroup([satellite,labels]);
              L.control.layers(
                {'Mapa de ruas':streets,'Satélite com nomes':satelliteHybrid},
                null,{collapsed:false,position:'topright'}
              ).addTo(map);

              const marker=L.marker(center).addTo(map);
              marker.bindPopup('<b>MAPUTO</b><br>Moçambique<br>Centro da cidade').openPopup();
              L.circle(center,{radius:1200,color:'#62e0e2',weight:2,fillOpacity:0.08}).addTo(map);
              const title=L.control({position:'bottomleft'});
              title.onAdd=function(){
                const div=L.DomUtil.create('div','map-title');
                div.textContent='JARVIS • MAPUTO, MOÇAMBIQUE';
                return div;
              };
              title.addTo(map);
              L.control.scale({imperial:false}).addTo(map);
            </script></body></html>
        """.trimIndent()
        map.loadDataWithBaseURL("https://jarvis.local/", html, "text/html", "UTF-8", null)
    }

    override fun onDestroy() {
        // Release the WebView and its renderer resources with the Activity.
        super.onDestroy()
    }
}
