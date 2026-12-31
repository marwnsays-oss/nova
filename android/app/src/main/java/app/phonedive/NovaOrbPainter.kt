package app.phonedive

import android.content.Context
import android.graphics.Canvas
import android.graphics.RuntimeShader
import android.os.Build
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the Nova orb straight onto any Canvas.
 *
 * The floating control over other apps is not a view of its own: it is painted by the
 * accessibility overlay's canvas, so the same orb that lives on Nova's home screen is drawn here
 * with the same maths (aura, harmonic blob, thinking dots, speaking rings).
 */
object NovaOrbPainter {

    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPath = Path()

    // AGSL "Siri Wave" port (MIT, aaaa-zhen/glsl-playground). Used on Android 13 and newer;
    // older phones keep the Canvas orb below.
    private var siriSource: String? = null
    private var siriShader: RuntimeShader? = null
    private val siriPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Loads the shader source once. Safe to call on every session start. */
    fun prime(context: Context) {
        if (siriSource != null) return
        siriSource = runCatching {
            context.resources.openRawResource(R.raw.nova_siri_wave).bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    private const val CORE = 0xFF2F7BFF.toInt()
    private const val AURA = 0xFF3B82F6.toInt()
    private const val ACCENT = 0xFF9BD9FF.toInt()

    /**
     * @param radius the orb body radius in pixels
     * @param level  smoothed microphone energy, 0..1
     * @param t      seconds since the session started, for the breathing and orbiting motion
     */
    fun draw(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        state: NovaOrbView.OrbState,
        level: Float,
        t: Float,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawSiri(canvas, cx, cy, radius, state, level, t)) return
        val scale = when (state) {
            NovaOrbView.OrbState.IDLE -> 0.84f
            NovaOrbView.OrbState.LISTENING -> 1.00f
            NovaOrbView.OrbState.THINKING -> 0.90f
            NovaOrbView.OrbState.SPEAKING -> 1.04f
        }
        val r = radius * scale
        val lvl = level.coerceIn(0f, 1f)

        drawAura(canvas, cx, cy, r, t, lvl)
        drawBlob(canvas, cx, cy, r, t, lvl, state == NovaOrbView.OrbState.LISTENING)
        when (state) {
            NovaOrbView.OrbState.THINKING -> drawOrbitingDots(canvas, cx, cy, r, t)
            NovaOrbView.OrbState.SPEAKING -> drawPulseRings(canvas, cx, cy, r, t)
            else -> Unit
        }
    }

    private fun drawAura(canvas: Canvas, cx: Float, cy: Float, radius: Float, t: Float, level: Float) {
        val breath = 1f + 0.08f * sin(t * 1.6f) + 0.20f * level
        val auraRadius = radius * 1.9f * breath
        auraPaint.shader = RadialGradient(
            cx, cy, auraRadius,
            intArrayOf(withAlpha(AURA, 130), withAlpha(AURA, 0)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, auraRadius, auraPaint)
    }

    private fun drawBlob(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        t: Float,
        level: Float,
        listening: Boolean,
    ) {
        val reactivity = if (listening) 1f + level * 2.2f else 1f
        val wobble = radius * 0.10f * reactivity
        blobPath.rewind()
        val steps = 90
        for (i in 0..steps) {
            val angle = (i.toFloat() / steps) * (2f * PI.toFloat())
            val deform = wobble * (
                0.55f * sin(3f * angle + t * 1.9f) +
                    0.30f * sin(5f * angle - t * 2.6f) +
                    0.15f * sin(8f * angle + t * 3.3f)
                )
            val rr = radius + deform
            val x = cx + rr * cos(angle)
            val y = cy + rr * sin(angle)
            if (i == 0) blobPath.moveTo(x, y) else blobPath.lineTo(x, y)
        }
        blobPath.close()
        blobPaint.shader = RadialGradient(
            cx, cy - radius * 0.35f, radius * 1.6f,
            intArrayOf(lighten(CORE, 0.35f), CORE, darken(CORE, 0.25f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(blobPath, blobPaint)
    }

    private fun drawOrbitingDots(canvas: Canvas, cx: Float, cy: Float, radius: Float, t: Float) {
        val orbitRadius = radius * 1.35f
        val head = t * 3.4f
        for (i in 0 until 7) {
            val angle = head - i * 0.42f
            val fade = 1f - i / 7f
            dotPaint.color = withAlpha(ACCENT, (210 * fade).toInt())
            canvas.drawCircle(
                cx + orbitRadius * cos(angle),
                cy + orbitRadius * sin(angle),
                radius * 0.055f * (0.5f + fade),
                dotPaint,
            )
        }
    }

    private fun drawPulseRings(canvas: Canvas, cx: Float, cy: Float, radius: Float, t: Float) {
        ringPaint.strokeWidth = radius * 0.05f
        for (i in 0 until 3) {
            val phase = ((t * 0.55f) + i / 3f) % 1f
            val ringRadius = radius * (1.05f + phase * 0.55f)
            ringPaint.color = withAlpha(ACCENT, ((1f - phase) * 160).toInt())
            canvas.drawCircle(cx, cy, ringRadius, ringPaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun lighten(color: Int, amount: Float): Int = Color.rgb(
        (Color.red(color) + (255 - Color.red(color)) * amount).toInt(),
        (Color.green(color) + (255 - Color.green(color)) * amount).toInt(),
        (Color.blue(color) + (255 - Color.blue(color)) * amount).toInt(),
    )

    private fun darken(color: Int, amount: Float): Int = Color.rgb(
        (Color.red(color) * (1 - amount)).toInt(),
        (Color.green(color) * (1 - amount)).toInt(),
        (Color.blue(color) * (1 - amount)).toInt(),
    )

    /**
     * Draws the ported Siri Wave shader around the orb centre. Returns false when the shader is
     * unavailable (older API level or a compile failure), so the caller can fall back.
     */
    private fun drawSiri(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        state: NovaOrbView.OrbState,
        level: Float,
        t: Float,
    ): Boolean {
        val source = siriSource ?: return false
        val shader = siriShader ?: runCatching { RuntimeShader(source) }.getOrNull()?.also { siriShader = it }
            ?: return false
        val side = radius * 4.2f
        // Listening tracks the microphone; the other states keep a calm glow.
        val energy = when (state) {
            NovaOrbView.OrbState.LISTENING -> level.coerceIn(0f, 1f)
            NovaOrbView.OrbState.SPEAKING -> 0.35f + 0.25f * level.coerceIn(0f, 1f)
            NovaOrbView.OrbState.THINKING -> 0.12f
            NovaOrbView.OrbState.IDLE -> 0.04f
        }
        return runCatching {
            shader.setFloatUniform("iResolution", side, side)
            shader.setFloatUniform("iTime", t)
            shader.setFloatUniform("uLevel", energy)
            siriPaint.shader = shader
            canvas.save()
            canvas.translate(cx - side / 2f, cy - side / 2f)
            canvas.drawRect(0f, 0f, side, side, siriPaint)
            canvas.restore()
            siriPaint.shader = null
            true
        }.getOrDefault(false)
    }
}
