package app.phonedive

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Keeps every Nova orb on screen in step with the assistant.
 *
 * The voice session lives in AgentService, which reports its [AgentState] and microphone level to
 * [Overlay]. Overlay and [TtsEngine] forward both here, and any NovaOrbView that registers a
 * listener follows along. Nothing here owns state of its own beyond the latest values, so the
 * MainActivity orb and the floating orb never disagree.
 */
object NovaOrbHost {

    private val main = Handler(Looper.getMainLooper())
    private val stateListeners = CopyOnWriteArrayList<(NovaOrbView.OrbState) -> Unit>()
    private val levelListeners = CopyOnWriteArrayList<(Float) -> Unit>()
    private val replyListeners = CopyOnWriteArrayList<(String) -> Unit>()

    @Volatile private var agentState: AgentState = AgentState.IDLE
    @Volatile private var speaking = false

    /** Latest orb state, for a view that attaches mid-session. */
    val current: NovaOrbView.OrbState get() = orbState()

    fun addStateListener(listener: (NovaOrbView.OrbState) -> Unit) {
        stateListeners.addIfAbsent(listener)
        main.post { listener(orbState()) }
    }

    fun removeStateListener(listener: (NovaOrbView.OrbState) -> Unit) {
        stateListeners.remove(listener)
    }

    fun addLevelListener(listener: (Float) -> Unit) {
        levelListeners.addIfAbsent(listener)
    }

    fun removeLevelListener(listener: (Float) -> Unit) {
        levelListeners.remove(listener)
    }

    /** Called from Overlay whenever the session changes state. */
    fun onAgentState(state: AgentState) {
        agentState = state
        // A new listening round or a finished turn ends any speech that was in flight.
        if (state == AgentState.LISTENING || state == AgentState.FOLLOW_UP || state == AgentState.THINKING) {
            speaking = false
        }
        publishState()
    }

    /** The assistant's answer text, so the home screen can show what Nova said. */
    fun onReply(text: String) {
        main.post { replyListeners.forEach { it(text) } }
    }

    fun addReplyListener(listener: (String) -> Unit) {
        replyListeners.addIfAbsent(listener)
    }

    fun removeReplyListener(listener: (String) -> Unit) {
        replyListeners.remove(listener)
    }

    /** Called from TtsEngine when Nova starts or stops talking. */
    fun onSpeaking(on: Boolean) {
        if (speaking == on) return
        speaking = on
        publishState()
    }

    /** Normalised microphone energy, 0..1, straight from the voice engine. */
    fun onLevel(rms: Float) {
        val level = ((rms + 2f) / 12f).coerceIn(0f, 1f)
        main.post { levelListeners.forEach { it(level) } }
    }

    private fun orbState(): NovaOrbView.OrbState {
        if (speaking) return NovaOrbView.OrbState.SPEAKING
        return when (agentState) {
            AgentState.LISTENING, AgentState.FOLLOW_UP, AgentState.HEARING,
            AgentState.WAKE, AgentState.RECORDING -> NovaOrbView.OrbState.LISTENING
            AgentState.THINKING, AgentState.FINISHING, AgentState.ACTING,
            AgentState.WAITING -> NovaOrbView.OrbState.THINKING
            AgentState.IDLE, AgentState.DONE -> NovaOrbView.OrbState.IDLE
        }
    }

    private fun publishState() {
        main.post {
            val state = orbState()
            stateListeners.forEach { it(state) }
        }
    }
}
