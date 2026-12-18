package tw.buswake

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object Stops {
    val KNOWN = mapOf(
        "市府轉運站" to doubleArrayOf(25.0407748, 121.5650189),
        "聯合報" to doubleArrayOf(25.0410798, 121.5623559),
        "捷運行天宮站(松江路)" to doubleArrayOf(25.0594133, 121.5331615),
        "又一村" to doubleArrayOf(25.13436, 121.78273)
    )
    val OUT = listOf("基隆女中", "義九路口", "義七路口", "義六路口", "義四路口", "義二路口", "仁二路(二信循環站)", "潭美公園", "聯合報", "市府轉運站")
    val BACK = listOf("市府轉運站", "潭美公園", "電力公司(廟口夜市)", "愛六路口", "劉銘傳路口", "愛九路口", "仁一路27號", "月眉路口", "基隆女中")
    val EXTRA_OUT = listOf("捷運行天宮站(松江路)")
    val EXTRA_BACK = listOf("又一村")
    val BUS = mapOf("捷運行天宮站(松江路)" to "1550A")
    val MODES = listOf(500, 1000, 2000)
    val VIBES = listOf(
        "長震" to longArrayOf(0, 700, 250, 700, 250),
        "急促" to longArrayOf(0, 150, 100, 150, 100, 150, 400),
        "不停" to longArrayOf(0, 2000, 150),
        "不震" to null
    )
    const val BBOX = "24.98,121.50,25.18,121.82"

    fun pickerList(dir: String) = if (dir == "out") EXTRA_OUT + OUT else EXTRA_BACK + BACK
    fun label(n: String) = (BUS[n]?.let { "$it " } ?: "") + n
    fun dirLabel(dir: String) = if (dir == "out") "去程" else "回程"
}

object Geo {
    fun dist(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val r = Math.PI / 180
        val dLa = (bLat - aLat) * r
        val dLo = (bLng - aLng) * r
        val h = sin(dLa / 2) * sin(dLa / 2) + cos(aLat * r) * cos(bLat * r) * sin(dLo / 2) * sin(dLo / 2)
        return 2 * 6371000.0 * asin(sqrt(h))
    }

    fun fmt(m: Double): String = when {
        m >= 10000 -> String.format("%.0f 公里", m / 1000)
        m >= 1000 -> String.format("%.1f 公里", m / 1000)
        else -> "${m.roundToInt()} 公尺"
    }

    fun fmt(m: Int) = fmt(m.toDouble())
}

class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("buswake", Context.MODE_PRIVATE)

    var mode: Int
        get() = p.getInt("mode", 1000)
        set(v) = p.edit().putInt("mode", v).apply()

    var volume: Int
        get() = p.getInt("volume", 100)
        set(v) = p.edit().putInt("volume", v).apply()

    var soundUri: String?
        get() = p.getString("soundUri", null)
        set(v) = p.edit().putString("soundUri", v).apply()

    var soundTitle: String?
        get() = p.getString("soundTitle", null)
        set(v) = p.edit().putString("soundTitle", v).apply()

    var vibeOnly: Boolean
        get() = p.getBoolean("vibeOnly", false)
        set(v) = p.edit().putBoolean("vibeOnly", v).apply()

    var beep: Boolean
        get() = p.getBoolean("beep", false)
        set(v) = p.edit().putBoolean("beep", v).apply()

    var vibe: Int
        get() = p.getInt("vibe", 0)
        set(v) = p.edit().putInt("vibe", v).apply()

    var osmTried: Long
        get() = p.getLong("osmTried", 0L)
        set(v) = p.edit().putLong("osmTried", v).apply()

    private fun obj(k: String): JSONObject = try {
        JSONObject(p.getString(k, "{}") ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    private fun put(k: String, o: JSONObject) = p.edit().putString(k, o.toString()).apply()

    private fun arr(a: JSONArray?) = a?.let { doubleArrayOf(it.getDouble(0), it.getDouble(1)) }

    fun pos(n: String): DoubleArray? =
        arr(obj("custom").optJSONArray(n)) ?: Stops.KNOWN[n] ?: arr(obj("osm").optJSONArray(n))

    fun isCustom(n: String) = obj("custom").has(n)

    fun setCustom(n: String, lat: Double, lng: Double) {
        val o = obj("custom")
        o.put(n, JSONArray().put(lat).put(lng))
        put("custom", o)
    }

    fun addOsm(found: Map<String, DoubleArray>) {
        val o = obj("osm")
        for ((n, v) in found) o.put(n, JSONArray().put(v[0]).put(v[1]))
        put("osm", o)
    }

    fun today(): String {
        val c = Calendar.getInstance()
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.MONTH) + 1}-${c.get(Calendar.DAY_OF_MONTH)}"
    }

    fun defaultStop(dir: String): String =
        if (dir == "out") {
            if (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) "捷運行天宮站(松江路)" else "聯合報"
        } else "又一村"

    fun stopFor(dir: String): String {
        val o = obj("override").optJSONObject(dir)
        return if (o != null && o.optString("day") == today()) o.optString("name") else defaultStop(dir)
    }

    fun setOverride(dir: String, name: String) {
        val o = obj("override")
        o.put(dir, JSONObject().put("name", name).put("day", today()))
        put("override", o)
    }

    fun clearOverride(dir: String) {
        val o = obj("override")
        o.remove(dir)
        put("override", o)
    }

    fun setActive(dir: String, target: String) =
        p.edit().putString("activeDir", dir).putString("activeTarget", target).apply()

    fun clearActive() = p.edit().remove("activeDir").remove("activeTarget").apply()

    fun active(): Pair<String, String>? {
        val d = p.getString("activeDir", null) ?: return null
        val t = p.getString("activeTarget", null) ?: return null
        return d to t
    }

    fun nearest(lat: Double, lng: Double): Pair<String, Double>? {
        var best: Pair<String, Double>? = null
        for (n in (Stops.OUT + Stops.BACK).distinct()) {
            val q = pos(n) ?: continue
            val d = Geo.dist(lat, lng, q[0], q[1])
            if (best == null || d < best.second) best = n to d
        }
        return best
    }
}
