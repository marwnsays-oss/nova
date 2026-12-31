package app.phonedive

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Debug-only preview of the Nova orb, used by the emulator screenshot job.
 *
 * It lives in src/debug, so it is never part of a release build. Launch it with
 * `adb shell am start -n app.nova/app.phonedive.OrbPreviewActivity --es state listening`
 * and it shows the orb on the same dark background the assistant uses, in that state.
 */
class OrbPreviewActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var orb: NovaOrbView? = null
    private var state = NovaOrbView.OrbState.IDLE
    private var phase = 0.0

    private val tick = object : Runnable {
        override fun run() {
            val view = orb ?: return
            if (state == NovaOrbView.OrbState.LISTENING || state == NovaOrbView.OrbState.SPEAKING) {
                phase += 0.25
                // A believable voice envelope: 0.15 .. 0.95, wobbling.
                view.inputLevel = (0.55f + 0.4f * sin(phase).toFloat() * abs(cos(phase / 3.0)).toFloat()).coerceIn(0.1f, 1f)
            } else {
                view.inputLevel = 0.1f
            }
            handler.postDelayed(this, 90L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requested = intent.getStringExtra("state")?.lowercase() ?: "idle"
        state = when (requested) {
            "listening" -> NovaOrbView.OrbState.LISTENING
            "thinking" -> NovaOrbView.OrbState.THINKING
            "speaking" -> NovaOrbView.OrbState.SPEAKING
            else -> NovaOrbView.OrbState.IDLE
        }
        NovaOrbPainter.prime(this)

        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF06090F.toInt(), 0xFF121C30.toInt(), 0xFF080D18.toInt()),
            )
        }
        val view = NovaOrbView(this).apply {
            setColors(0xFF2F7BFF.toInt(), 0xFF3B82F6.toInt(), 0xFF7FD0FF.toInt())
            state = this@OrbPreviewActivity.state
        }
        orb = view
        val side = (resources.displayMetrics.widthPixels * 0.46f).toInt()
        root.addView(view, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        root.addView(TextView(this).apply {
            text = "orb preview: $requested"
            setTextColor(0xFF9FB4D0.toInt())
            textSize = 12f
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = 80
        })
        setContentView(root)
        handler.post(tick)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }
}
