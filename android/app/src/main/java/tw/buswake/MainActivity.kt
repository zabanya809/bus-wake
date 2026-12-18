package tw.buswake

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var store: Store
    private val toLabels = HashMap<String, TextView>()
    private lateinit var msg: TextView
    private lateinit var track: LinearLayout
    private lateinit var dest: TextView
    private lateinit var dist: TextView
    private lateinit var near: TextView
    private lateinit var accT: TextView
    private lateinit var spd: TextView
    private lateinit var thr: TextView
    private lateinit var fixes: LinearLayout
    private lateinit var batBtn: View
    private lateinit var fsiBtn: View
    private lateinit var notifBtn: View
    private val modeBtns = ArrayList<Pair<Int, TextView>>()
    private val vibeBtns = ArrayList<TextView>()
    private lateinit var volLabel: TextView
    private lateinit var soundLabel: TextView
    private lateinit var beepBtn: TextView
    private lateinit var vibeOnlyBtn: TextView
    private var pendingDir: String? = null
    private var resumed = false
    private val h = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        window.statusBarColor = C.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        TrackService.ensureChannels(this)
        setContentView(build())
        Overpass.maybeLookup(this) { runOnUiThread { renderTrips() } }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        TrackService.listeners.add(listener)
        renderTrips()
        renderModes()
        renderSound()
        renderFixes()
        render()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        TrackService.listeners.remove(listener)
    }

    private fun build(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(C.BG); isFillViewport = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(18), dp(14), dp(40))
        }
        scroll.addView(col)
        col.addView(label("公車叫醒我", 30f, bold = true))
        col.addView(label("今天有搭車再按。按下去就開始追蹤，螢幕關掉、切去別的 App 也會繼續。快到站時一直響、一直震，直到你按「我醒了」。", 15f, C.MUTE).apply {
            setPadding(0, dp(4), 0, dp(12))
        })

        val trips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        trips.addView(tripCol("out", C.ACC), lp(0, WRAP, 1f, end = dp(6)))
        trips.addView(tripCol("back", C.ACC2), lp(0, WRAP, 1f, start = dp(6)))
        col.addView(trips)

        msg = label("", 15f, C.MUTE).apply { setPadding(0, dp(8), 0, 0) }
        col.addView(msg)

        track = card()
        dest = label("—", 17f)
        dist = label("定位中…", 44f, bold = true)
        track.addView(dest)
        track.addView(dist)
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        near = stat(r1, "最近的 2088 站牌")
        accT = stat(r1, "定位精準度")
        spd = stat(r2, "時速")
        thr = stat(r2, "多近叫你")
        track.addView(r1, lp(top = dp(8)))
        track.addView(r2, lp(top = dp(8)))
        track.addView(btn("停止追蹤", C.INK, C.CARD, 20f).apply {
            minHeight = dp(60)
            setOnClickListener {
                startService(Intent(this@MainActivity, TrackService::class.java).setAction(TrackService.ACTION_STOP))
                say("已停止追蹤。")
            }
        }, lp(top = dp(12)))
        track.addView(btn("我現在就在下車站，記下這裡").apply { setOnClickListener { learn() } }, lp(top = dp(10)))
        track.visibility = View.GONE
        col.addView(track, lp(top = dp(12)))

        fixes = card()
        fixes.addView(label("讓叫醒更可靠", 18f, bold = true))
        fixes.addView(label("手機有些設定會擋住背景叫醒，按下面的按鈕到系統設定打開。", 14f, C.MUTE).apply { setPadding(0, dp(4), 0, 0) })
        batBtn = btn("允許在背景一直執行（不被省電關掉）").apply { setOnClickListener { openBattery() } }
        fsiBtn = btn("允許鎖螢幕時跳出叫醒畫面").apply { setOnClickListener { openFsi() } }
        notifBtn = btn("打開通知").apply { setOnClickListener { openNotif() } }
        fixes.addView(batBtn, lp(top = dp(10)))
        fixes.addView(fsiBtn, lp(top = dp(10)))
        fixes.addView(notifBtn, lp(top = dp(10)))
        col.addView(fixes, lp(top = dp(12)))

        val modes = card()
        modes.addView(label("提早多少叫我", 18f, bold = true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Stops.MODES.forEachIndexed { i, m ->
            val b = btn(Geo.fmt(m)).apply {
                setOnClickListener {
                    store.mode = m
                    renderModes()
                    render()
                }
            }
            modeBtns.add(m to b)
            row.addView(b, lp(0, WRAP, 1f, start = if (i == 0) 0 else dp(8)))
        }
        modes.addView(row, lp(top = dp(10)))
        col.addView(modes, lp(top = dp(12)))

        val sound = card()
        sound.addView(label("鈴聲", 18f, bold = true))
        volLabel = label("", 15f)
        sound.addView(volLabel, lp(top = dp(8)))
        sound.addView(SeekBar(this).apply {
            max = 9
            progress = (store.volume / 10 - 1).coerceIn(0, 9)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        store.volume = (value + 1) * 10
                        renderSound()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }, lp(top = dp(4)))
        soundLabel = label("", 15f)
        sound.addView(soundLabel, lp(top = dp(12)))
        val srow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        srow.addView(btn("選鈴聲").apply { setOnClickListener { pickSound() } }, lp(0, WRAP, 1f))
        beepBtn = btn("用嗶嗶聲").apply {
            setOnClickListener {
                store.beep = true
                store.vibeOnly = false
                renderSound()
            }
        }
        srow.addView(beepBtn, lp(0, WRAP, 1f, start = dp(8)))
        sound.addView(srow, lp(top = dp(6)))
        sound.addView(btn("從手機選音樂檔").apply { setOnClickListener { pickFile() } }, lp(top = dp(8)))
        vibeOnlyBtn = btn("只震動（不響）").apply {
            setOnClickListener {
                store.vibeOnly = !store.vibeOnly
                if (store.vibeOnly && Stops.VIBES[store.vibe].second == null) store.vibe = 0
                renderSound()
                say(if (store.vibeOnly) "已改成只震動，叫醒時不會響。" else "已恢復響鈴加震動。")
            }
        }
        sound.addView(vibeOnlyBtn, lp(top = dp(8)))
        sound.addView(label("震動方式", 15f), lp(top = dp(12)))
        val vrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Stops.VIBES.forEachIndexed { i, v ->
            val b = btn(v.first, size = 14f).apply {
                setOnClickListener {
                    if (store.vibeOnly && v.second == null) {
                        say("只震動時不能選不震，不然叫醒時會完全沒有聲音和震動。")
                    } else {
                        store.vibe = i
                        renderSound()
                    }
                }
            }
            vibeBtns.add(b)
            vrow.addView(b, lp(0, WRAP, 1f, start = if (i == 0) 0 else dp(6)))
        }
        sound.addView(vrow, lp(top = dp(6)))
        sound.addView(btn("試響一下").apply { setOnClickListener { testRing() } }, lp(top = dp(12)))
        col.addView(sound, lp(top = dp(12)))

        val notes = card()
        notes.addView(label("使用前要知道", 18f, bold = true))
        notes.addView(label(
            "• 預設：去程搭 2088 到聯合報；週五去程搭泰樂客運 1550A 到捷運行天宮站(松江路)；回程到又一村。按「換下車站」可以改，改的只算當天。\n" +
                "• 按了去程或回程才會開始定位，沒按就完全不會追蹤。追蹤時通知列會一直有一則「往…」，按它的「停止追蹤」也能關掉。\n" +
                "• 叫醒時會把鬧鐘音量暫時調到你設的鈴聲大小（預設最大），用的是鬧鐘音量，所以手機靜音也會響。按「我醒了」停一分鐘，下車後記得停止追蹤。追蹤最多 3 小時會自己停。\n" +
                "• 又一村的位置是從地圖查的，不準的話可以在「換下車站」的地圖上點一下，或到站時按「記下這裡」改掉。\n" +
                "• 1550A 下國道後第一站是民權松江路口，下一站就是行天宮，建議週五設 1 公里以上。",
            14f, C.MUTE
        ).apply { setPadding(0, dp(6), 0, 0); setLineSpacing(0f, 1.25f) })
        col.addView(notes, lp(top = dp(12)))
        return scroll
    }

    private fun tripCol(dir: String, color: Int): View {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = round(color, 18)
            minimumHeight = dp(150)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { startTrip(dir) }
        }
        b.addView(label(Stops.dirLabel(dir), 34f, C.CARD, true).apply { gravity = Gravity.CENTER })
        val to = label("", 15f, C.CARD).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
        toLabels[dir] = to
        b.addView(to)
        b.contentDescription = Stops.dirLabel(dir)
        c.addView(b, lp(MATCH, WRAP))
        c.addView(link("換下車站").apply { setOnClickListener { openPicker(dir) } }, lp(MATCH, WRAP))
        return c
    }

    private fun stat(row: LinearLayout, name: String): TextView {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(name, 13f, C.MUTE))
        val v = label("—", 16f, bold = true)
        box.addView(v)
        row.addView(box, lp(0, WRAP, 1f))
        return v
    }

    private fun say(s: String) {
        msg.text = s
    }

    private fun renderTrips() {
        for ((dir, tv) in toLabels) {
            val n = store.stopFor(dir)
            val bus = Stops.BUS[n]?.let { "搭 $it，" } ?: ""
            tv.text = bus + "到 " + n + if (store.pos(n) == null) "（待設定）" else ""
        }
    }

    private fun renderModes() {
        for ((m, b) in modeBtns) {
            val on = m == store.mode
            b.background = round(if (on) C.ACC else C.BG, 10, if (on) null else C.LINE)
            b.setTextColor(if (on) C.CARD else C.INK)
        }
    }

    private fun renderFixes() {
        val pm = getSystemService(PowerManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        val bat = !pm.isIgnoringBatteryOptimizations(packageName)
        val fsi = Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()
        val notif = !nm.areNotificationsEnabled()
        batBtn.visibility = if (bat) View.VISIBLE else View.GONE
        fsiBtn.visibility = if (fsi) View.VISIBLE else View.GONE
        notifBtn.visibility = if (notif) View.VISIBLE else View.GONE
        fixes.visibility = if (bat || fsi || notif) View.VISIBLE else View.GONE
    }

    private fun render() {
        val r = TrackService.running
        track.visibility = if (r) View.VISIBLE else View.GONE
        if (r) {
            dest.text = "往 " + Stops.label(TrackService.target ?: "")
            dist.text = when {
                !TrackService.hasFix -> "定位中…"
                TrackService.dist.isNaN() -> "下車站缺座標"
                else -> "還有 " + Geo.fmt(TrackService.dist)
            }
            accT.text = if (TrackService.hasFix) "±${TrackService.acc.roundToInt()} 公尺" else "—"
            spd.text = if (TrackService.speed.isNaN()) "—" else "${(TrackService.speed * 3.6f).roundToInt()} 公里/時"
            near.text = if (TrackService.hasFix) {
                store.nearest(TrackService.lat, TrackService.lng)?.let { "${it.first}（${Geo.fmt(it.second)}）" } ?: "—"
            } else "—"
            thr.text = Geo.fmt(store.mode) + " 內"
            if (TrackService.ringing && resumed) startActivity(Intent(this, AlarmActivity::class.java))
        }
        TrackService.error?.let {
            say(it)
            TrackService.error = null
        }
    }

    private fun startTrip(dir: String) {
        val n = store.stopFor(dir)
        val p = store.pos(n)
        if (p == null) {
            say("「$n」還沒有位置。請先在地圖上點一下它的位置。")
            openPicker(dir)
            return
        }
        val need = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION)
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) {
            pendingDir = dir
            requestPermissions(need.toTypedArray(), 1)
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        if (Build.VERSION.SDK_INT >= 28 && !lm.isLocationEnabled) {
            say("手機的定位是關著的，請先打開定位再按一次。")
            try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (e: Exception) { }
            return
        }
        val i = Intent(this, TrackService::class.java)
            .setAction(TrackService.ACTION_START)
            .putExtra("dir", dir)
            .putExtra("target", n)
        startForegroundService(i)
        say(Stops.dirLabel(dir) + "追蹤中，可以關螢幕了。")
        h.postDelayed({ render() }, 300)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 1) return
        val dir = pendingDir ?: return
        pendingDir = null
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            say("沒有拿到精確位置權限，叫不醒你。請到 設定 > 應用程式 > 公車叫醒我 > 權限，把位置設成「使用 App 時允許」並打開「使用精確位置」。")
            return
        }
        renderFixes()
        startTrip(dir)
    }

    private fun learn() {
        val t = TrackService.target
        if (t == null || !TrackService.hasFix) {
            say("還沒定位到，等一下再按。")
            return
        }
        store.setCustom(t, TrackService.lat, TrackService.lng)
        renderTrips()
        render()
        say("已記下「$t」的位置，下次會用這裡。")
    }

    private fun testRing() {
        if (TrackService.ringing) return
        h.removeCallbacks(stopTest)
        Alarm.start(this)
        h.postDelayed(stopTest, 3000)
        say(if (store.vibeOnly) "這就是叫醒你時的震動。" else "這就是叫醒你時的聲音和大小。")
    }

    private val stopTest = Runnable { if (!TrackService.ringing) Alarm.stop(this) }

    private fun soundName(): String {
        if (store.vibeOnly) return "不響（只震動）"
        if (store.beep) return "嗶嗶聲"
        val uri = store.soundUri?.let { Uri.parse(it) } ?: return "手機預設的鬧鐘鈴聲"
        store.soundTitle?.let { return "$it（手機音檔）" }
        return try {
            RingtoneManager.getRingtone(this, uri)?.getTitle(this) ?: "自選鈴聲"
        } catch (e: Exception) {
            "自選鈴聲"
        }
    }

    private fun renderSound() {
        volLabel.text = "鈴聲大小：${store.volume}%"
        soundLabel.text = "鈴聲：" + soundName()
        val b = store.beep && !store.vibeOnly
        beepBtn.background = round(if (b) C.ACC else C.BG, 10, if (b) null else C.LINE)
        beepBtn.setTextColor(if (b) C.CARD else C.INK)
        val vo = store.vibeOnly
        vibeOnlyBtn.background = round(if (vo) C.ACC else C.BG, 10, if (vo) null else C.LINE)
        vibeOnlyBtn.setTextColor(if (vo) C.CARD else C.INK)
        vibeBtns.forEachIndexed { i, v ->
            val on = i == store.vibe
            v.background = round(if (on) C.ACC else C.BG, 10, if (on) null else C.LINE)
            v.setTextColor(if (on) C.CARD else C.INK)
        }
    }

    private fun pickSound() {
        val cur = store.soundUri?.let { Uri.parse(it) } ?: Alarm.defaultUri()
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "選叫醒鈴聲")
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, cur)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, 5)
        } catch (e: Exception) {
            say("這支手機打不開鈴聲清單，可以改用嗶嗶聲。")
        }
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/*")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, 6)
        } catch (e: Exception) {
            say("這支手機打不開檔案選擇器。")
        }
    }

    private fun fileName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 6 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            store.soundUri = uri.toString()
            store.soundTitle = fileName(uri)?.substringBeforeLast('.') ?: "自選音檔"
            store.beep = false
            store.vibeOnly = false
            renderSound()
            say("已換成「${store.soundTitle}」，可以按試響一下聽聽看。檔案被刪掉的話會改用手機預設的鬧鐘鈴聲。")
            return
        }
        if (requestCode != 5 || resultCode != RESULT_OK || data == null) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        store.soundUri = uri?.toString()
        store.soundTitle = null
        store.beep = false
        store.vibeOnly = false
        renderSound()
        say("已換成「${soundName()}」，可以按試響一下聽聽看。")
    }

    private fun openPicker(dir: String) {
        startActivity(Intent(this, PickerActivity::class.java).putExtra("dir", dir))
    }

    private fun open(vararg intents: Intent) {
        for (i in intents) {
            try {
                startActivity(i)
                return
            } catch (e: Exception) {
            }
        }
    }

    private fun openBattery() {
        open(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
    }

    private fun openFsi() {
        if (Build.VERSION.SDK_INT >= 34) {
            open(
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun openNotif() {
        open(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }
}
