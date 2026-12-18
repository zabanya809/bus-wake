package tw.buswake

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

class PickerActivity : Activity() {
    private lateinit var store: Store
    private lateinit var dir: String
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var web: WebView
    private lateinit var msg: TextView
    private var mapReady = false
    private val h = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        dir = intent.getStringExtra("dir") ?: "out"
        window.statusBarColor = C.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.BG)
            setPadding(dp(14), dp(14), dp(14), dp(10))
        }
        root.addView(label(Stops.dirLabel(dir) + "下車站（今天）", 22f, bold = true))
        search = EditText(this).apply {
            hint = "搜尋站名"
            setSingleLine()
            textSize = 16f
            background = round(C.CARD, 10, C.LINE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = renderList()
            })
        }
        root.addView(search, lp(top = dp(8)))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val listScroll = ScrollView(this).apply {
            background = round(C.CARD, 10, C.LINE)
            addView(list)
        }
        root.addView(listScroll, lp(MATCH, 0, 1f, top = dp(8)))

        web = WebView(this)
        root.addView(web, lp(MATCH, 0, 1.3f, top = dp(8)))
        msg = label("點地圖可以把那裡設成「${store.stopFor(dir)}」的位置。地圖需要網路。", 14f, C.MUTE).apply {
            setPadding(0, dp(6), 0, 0)
        }
        root.addView(msg)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(btn("用我現在的位置", size = 14f).apply { setOnClickListener { useHere() } }, lp(0, WRAP, 1.4f))
        row.addView(btn("恢復預設", size = 14f).apply {
            setOnClickListener {
                store.clearOverride(dir)
                say("已恢復預設下車站。")
                render()
            }
        }, lp(0, WRAP, 1f, start = dp(6)))
        row.addView(btn("完成", C.ACC, C.CARD, 14f).apply { setOnClickListener { finish() } }, lp(0, WRAP, 0.8f, start = dp(6)))
        root.addView(row, lp(top = dp(8)))
        setContentView(root)

        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.userAgentString = web.settings.userAgentString + " BusWake/1.0"
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                mapReady = true
                pushMarkers()
            }
        }
        web.loadDataWithBaseURL("https://zabanya809.github.io/bus-wake/", MAP_HTML, "text/html", "utf-8", null)
        renderList()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    private fun say(s: String) {
        msg.text = s
    }

    private fun render() {
        renderList()
        pushMarkers()
    }

    private fun renderList() {
        list.removeAllViews()
        val q = search.text.toString().trim()
        val cur = store.stopFor(dir)
        val names = Stops.pickerList(dir).filter { q.isEmpty() || it.contains(q) }
        if (names.isEmpty()) {
            list.addView(label("找不到這個站名", 15f, C.MUTE).apply { setPadding(dp(12), dp(12), dp(12), dp(12)) })
            return
        }
        for (n in names) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                minimumHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                if (n == cur) setBackgroundColor(C.SEL)
                isClickable = true
                setOnClickListener {
                    store.setOverride(dir, n)
                    say("今天${Stops.dirLabel(dir)}改到「$n」。點地圖可以改它的位置。")
                    render()
                }
            }
            row.addView(label(n, 16f), lp(0, WRAP, 1f))
            val p = store.pos(n)
            val tag = when {
                p == null -> "缺座標，點地圖設定"
                store.isCustom(n) -> "你設的位置"
                else -> "有座標"
            }
            row.addView(label(tag, 13f, if (p == null) C.HOT else C.MUTE))
            list.addView(row)
        }
    }

    private fun pushMarkers() {
        if (!mapReady) return
        val cur = store.stopFor(dir)
        val a = JSONArray()
        for (n in Stops.pickerList(dir)) {
            val p = store.pos(n) ?: continue
            a.put(JSONObject().put("n", n).put("lat", p[0]).put("lng", p[1]).put("sel", n == cur))
        }
        web.evaluateJavascript("setMarkers($a)", null)
    }

    private fun setHere(lat: Double, lng: Double, how: String) {
        val n = store.stopFor(dir)
        store.setCustom(n, lat, lng)
        say("已把「$n」設在$how。")
        render()
    }

    inner class Bridge {
        @JavascriptInterface
        fun onTap(lat: Double, lng: Double) {
            runOnUiThread { setHere(lat, lng, "你點的位置") }
        }
    }

    @SuppressLint("MissingPermission")
    private fun useHere() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        try {
            val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            if (last != null && System.currentTimeMillis() - last.time < 20_000L) {
                setHere(last.latitude, last.longitude, "你現在的位置")
                return
            }
            say("定位中…")
            var done = false
            val l = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (done) return
                    done = true
                    lm.removeUpdates(this)
                    setHere(location.latitude, location.longitude, "你現在的位置")
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper())
            h.postDelayed({
                if (!done) {
                    done = true
                    lm.removeUpdates(l)
                    say("拿不到目前位置，到外面空曠一點再試，或直接點地圖。")
                }
            }, 25_000L)
        } catch (e: Exception) {
            say("拿不到目前位置。")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) useHere()
            else say("沒有位置權限，可以直接點地圖設定。")
        }
    }

    companion object {
        private val MAP_HTML = """
<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css">
<style>html,body,#m{height:100%;margin:0}#e{padding:14px;font:15px sans-serif;color:#4d6169}</style></head>
<body><div id="m"></div>
<script src="https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js"></script>
<script>
var map=null,layer=null;
if(window.L){
 map=L.map('m').setView([25.09,121.66],11);
 L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'&copy; OpenStreetMap'}).addTo(map);
 layer=L.layerGroup().addTo(map);
 map.on('click',function(e){Android.onTap(e.latlng.lat,e.latlng.lng)});
}else{document.getElementById('m').innerHTML='<div id="e">地圖載入失敗，需要網路。也可以用「用我現在的位置」。</div>'}
function setMarkers(a){
 if(!map)return;layer.clearLayers();var f=null;
 a.forEach(function(s){L.circleMarker([s.lat,s.lng],{radius:s.sel?12:7,color:s.sel?'#ff4d3d':'#1590a3',weight:s.sel?4:2,fillOpacity:.5}).bindTooltip(s.n).addTo(layer);if(s.sel)f=[s.lat,s.lng]});
 if(f)map.setView(f,15);
}
</script></body></html>
"""
    }
}
