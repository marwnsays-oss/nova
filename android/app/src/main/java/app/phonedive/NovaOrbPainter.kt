package app.phonedive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the Nova orb straight onto any Canvas.
 *
 * The floating control over other apps is not a view of its own: it is painted by the
 * accessibility overlay's canvas, so the same orb that lives on Nova's home screen is drawn here
 * with the same maths.
 *
 * The look is an iridescent glass sphere: a circular orb whose surface carries a slowly drifting
 * rainbow spectrum, with a bright specular highlight, a dark glassy rim and a soft outer bloom
 * that takes the orb's current colours. On Android 13 and newer the surface is a fragment shader
 * (res/raw/nova_orb_iridescent.agsl); older phones get a Canvas approximation of the same look.
 *
 * Attribution: the orb's animation states and the orbiting dots / pulse rings come from VoiceOrb
 * (https://github.com/Mark-Chu-19/voice-orb-android, MIT). An earlier version of this file ported
 * the "Siri Wave" shader from aaaa-zhen/glsl-playground (MIT); that notice stays in NOTICE.md.
 */
object NovaOrbPainter {

    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var glassSource: String? = null
    private var glassShader: RuntimeShader? = null

    /** The spectrum, red through violet, used by the Canvas fallback. */
    private val SPECTRUM = intArrayOf(
        0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(), 0xFF34C759.toInt(),
        0xFF32ADE6.toInt(), 0xFF5856D6.toInt(), 0xFFAF52DE.toInt(), 0xFFFF3B30.toInt(),
    )

    /** Loads the shader source once. Safe to call on every session start. */
    fun prime(context: Context) {
        if (glassSource != null) return
        glassSource = runCatching {
            context.resources.openRawResource(R.raw.nova_orb_iridescent).bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    /**
     * @param radius the orb body radius in pixels
     * @param level  smoothed microphone energy, 0..1
     * @param t      seconds since the session started, for the drifting spectrum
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
        val lvl = level.coerceIn(0f, 1f)
        val painted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            drawGlass(canvas, cx, cy, radius, state, lvl, t)
        if (!painted) drawFallback(canvas, cx, cy, radius, state, lvl, t)
        when (state) {
            NovaOrbView.OrbState.THINKING -> drawOrbitingDots(canvas, cx, cy, radius * 0.90f, t)
            NovaOrbView.OrbState.SPEAKING -> drawPulseRings(canvas, cx, cy, radius * 1.04f, t)
            else -> Unit
        }
    }

    /** The shader orb. Returns false when the shader is unavailable, so the caller can fall back. */
    private fun drawGlass(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        state: NovaOrbView.OrbState,
        level: Float,
        t: Float,
    ): Boolean {
        val source = glassSource ?: return false
        val shader = glassShader ?: runCatching { RuntimeShader(source) }.getOrNull()?.also { glassShader = it }
            ?: return false
        // The shader works in a square; four radii leaves room for the bloom.
        val side = radius * 4.0f
        val stateId = when (state) {
            NovaOrbView.OrbState.IDLE -> 0f
            NovaOrbView.OrbState.LISTENING -> 1f
            NovaOrbView.OrbState.THINKING -> 2f
            NovaOrbView.OrbState.SPEAKING -> 3f
        }
        return runCatching {
            shader.setFloatUniform("iResolution", side, side)
            shader.setFloatUniform("iTime", t)
            shader.setFloatUniform("uLevel", level)
            shader.setFloatUniform("uState", stateId)
            shader.setFloatUniform("uRadius", 2f * radius / side)
            shaderPaint.shader = shader
            canvas.save()
            canvas.translate(cx - side / 2f, cy - side / 2f)
            canvas.drawRect(0f, 0f, side, side, shaderPaint)
            canvas.restore()
            shaderPaint.shader = null
            true
        }.getOrDefault(false)
    }

    /** Canvas approximation of the glass orb, for phones older than Android 13. */
    private fun drawFallback(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        state: NovaOrbView.OrbState,
        level: Float,
        t: Float,
    ) {
        val scale = when (state) {
            NovaOrbView.OrbState.IDLE -> 0.84f
            NovaOrbView.OrbState.LISTENING -> 1.00f
            NovaOrbView.OrbState.THINKING -> 0.90f
            NovaOrbView.OrbState.SPEAKING -> 1.04f
        }
        val r = radius * scale * (1f + 0.05f * level)

        // Soft bloom, tinted by a rotation of the spectrum rather than one flat colour.
        val breath = 1f + 0.08f * sin(t * 1.6f) + 0.20f * level
        val auraRadius = r * 1.9f * breath
        auraPaint.shader = RadialGradient(
            cx, cy, auraRadius,
            intArrayOf(withAlpha(SPECTRUM[4], 120), withAlpha(SPECTRUM[6], 70), withAlpha(SPECTRUM[0], 0)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, auraRadius, auraPaint)

        // The rainbow body, slowly rotating.
        val sweep = SweepGradient(cx, cy, SPECTRUM, null)
        val matrix = Matrix()
        matrix.postRotate((t * 18f) % 360f, cx, cy)
        sweep.setLocalMatrix(matrix)
        bodyPaint.shader = sweep
        canvas.drawCircle(cx, cy, r, bodyPaint)

        // Glass shading: darken toward the edge, then a bright specular spot.
        bodyPaint.shader = RadialGradient(
            cx - r * 0.22f, cy - r * 0.30f, r * 1.25f,
            intArrayOf(0x66FFFFFF, 0x22FFFFFF, 0x66000000),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r, bodyPaint)
        bodyPaint.shader = null

        // Dark glassy rim and the thin bright edge.
        rimPaint.strokeWidth = r * 0.06f
        rimPaint.color = withAlpha(Color.BLACK, 150)
        canvas.drawCircle(cx, cy, r * 0.97f, rimPaint)
        rimPaint.strokeWidth = r * 0.02f
        rimPaint.color = withAlpha(Color.WHITE, 150)
        canvas.drawCircle(cx, cy, r * 1.01f, rimPaint)
    }

    private fun drawOrbitingDots(canvas: Canvas, cx: Float, cy: Float, radius: Float, t: Float) {
        val orbitRadius = radius * 1.35f
        val head = t * 3.4f
        for (i in 0 until 7) {
            val angle = head - i * 0.42f
            val fade = 1f - i / 7f
            dotPaint.color = withAlpha(SPECTRUM[(i + 3) % SPECTRUM.size], (210 * fade).toInt())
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
            ringPaint.color = withAlpha(SPECTRUM[(i * 2 + 4) % SPECTRUM.size], ((1f - phase) * 170).toInt())
            canvas.drawCircle(cx, cy, ringRadius, ringPaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
