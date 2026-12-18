package tw.buswake

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class AlarmActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var flip = false
    private lateinit var root: LinearLayout
    private lateinit var detail: TextView
    private val listener: () -> Unit = { refresh() }
    private val flash = object : Runnable {
        override fun run() {
            flip = !flip
            root.setBackgroundColor(if (flip) C.HOT2 else C.HOT)
            h.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = C.HOT

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(C.HOT)
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(label("快到站了！", 40f, C.CARD, true).apply { gravity = Gravity.CENTER })
        detail = label("", 22f, C.CARD).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(32)) }
        root.addView(detail)
        root.addView(btn("我醒了", C.CARD, 0xFFC0261A.toInt(), 30f).apply {
            minHeight = dp(110)
            setOnClickListener {
                send(TrackService.ACTION_WAKE)
            }
        }, lp(MATCH, WRAP))
        root.addView(btn("下車了，停止追蹤", 0x33FFFFFF, C.CARD, 18f).apply {
            minHeight = dp(64)
            setOnClickListener { send(TrackService.ACTION_STOP) }
        }, lp(MATCH, WRAP, top = dp(20)))
        root.addView(label("按「我醒了」會先安靜一分鐘，還沒下車又在範圍內就會再響。", 14f, C.CARD).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, 0)
        })
        setContentView(root)
    }

    private fun send(action: String) {
        startService(Intent(this, TrackService::class.java).setAction(action))
        finish()
    }

    override fun onResume() {
        super.onResume()
        TrackService.listeners.add(listener)
        refresh()
        h.removeCallbacks(flash)
        h.post(flash)
    }

    override fun onPause() {
        super.onPause()
        TrackService.listeners.remove(listener)
        h.removeCallbacks(flash)
    }

    private fun refresh() {
        if (!TrackService.ringing) {
            finish()
            return
        }
        val d = TrackService.dist
        detail.text = Stops.label(TrackService.target ?: "") + if (d.isNaN()) "" else "\n還有 " + Geo.fmt(d)
    }
}
