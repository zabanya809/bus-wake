package tw.buswake

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Overpass {
    fun maybeLookup(ctx: Context, done: () -> Unit) {
        val store = Store(ctx)
        val all = (Stops.OUT + Stops.BACK + Stops.EXTRA_BACK).distinct().filter { store.pos(it) == null }
        if (all.isEmpty() || store.osmTried > System.currentTimeMillis() - 86_400_000L) return
        store.osmTried = System.currentTimeMillis()
        Thread {
            try {
                val q = "[out:json][timeout:25];(" + all.joinToString("") { n ->
                    "node[\"highway\"=\"bus_stop\"][\"name\"=\"" + n.replace("\"", "\\\"") + "\"](" + Stops.BBOX + ");"
                } + ");out;"
                val c = URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.setRequestProperty("User-Agent", "BusWake/1.0 (github.com/zabanya809/bus-wake)")
                c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
                if (c.responseCode == 200) {
                    val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    val els = j.optJSONArray("elements")
                    val acc = HashMap<String, MutableList<DoubleArray>>()
                    if (els != null) {
                        for (i in 0 until els.length()) {
                            val e = els.getJSONObject(i)
                            val n = e.optJSONObject("tags")?.optString("name") ?: continue
                            if (n !in all || !e.has("lat")) continue
                            acc.getOrPut(n) { mutableListOf() }.add(doubleArrayOf(e.getDouble("lat"), e.getDouble("lon")))
                        }
                    }
                    val res = HashMap<String, DoubleArray>()
                    for ((n, ps) in acc) {
                        if (n == "又一村" && ps.size > 2) continue
                        res[n] = doubleArrayOf(ps.sumOf { it[0] } / ps.size, ps.sumOf { it[1] } / ps.size)
                    }
                    if (res.isNotEmpty()) {
                        store.addOsm(res)
                        done()
                    }
                }
                c.disconnect()
            } catch (e: Exception) {
            }
        }.start()
    }
}
