package com.zirakusa.gatewayhub.assistant.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.AndroidHands
import com.zirakusa.gatewayhub.assistant.AssistantActivity
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Prefs
import com.zirakusa.gatewayhub.assistant.Talk
import com.zirakusa.gatewayhub.assistant.Turn
import com.zirakusa.gatewayhub.assistant.Voice
import com.zirakusa.gatewayhub.assistant.VoskEars
import com.zirakusa.gatewayhub.ui.HubTheme

/**
 * Lucía as a floating bubble over whatever is on screen («Oye Lucía» with the app closed): a window of type
 * TYPE_APPLICATION_OVERLAY at the bottom, never the activity. It listens with the same recognizer as the app (words
 * appear as they are heard, the orb follows the voice), runs the order with Lucía's own rules, says the answer and fades
 * out. A «¿…?» listens again; what needs the full screen (a permission, counting) or the local model opens Lucía with
 * the same words. A touch outside or «Cancelar» closes it. Owned by [com.zirakusa.gatewayhub.assistant.WakeService],
 * which already holds the microphone as a foreground service, so nothing new has to start in the background.
 */
class LuciaOverlay(private val context: Context, private val onClosed: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val prefs = Prefs(context)
    val ui = OverlayState(prefs.name.shown)
    private val brain = Brain(AndroidHands(context))
    private val voice = Voice(context)
    private val lucia = AssistantState(brain).apply {
        voiceAnswers = false                    // the bubble says the answer itself, then decides what comes next
        message = { context.getString(it) }
        runStone = { work, done -> Thread({ val t = work(); main.post { done(t) } }, "lucia-overlay").start() }
        onTurn = { t -> main.removeCallbacks(settle); lastTurn = t; main.postDelayed(settle, SETTLE_MS) }
    }
    private val ears = VoskEars(context, heard = { text, final -> main.post { heard(text, final) } },
        level = { main.post { ui.hear(it) } }, failed = { code -> main.post { failed(code) } })
    /** The Whisper model chosen in Ajustes (a shared-folder file stays open while the bubble is). */
    private val documents = com.zirakusa.gatewayhub.assistant.local.LinkedModelFiles(context)
    private var host: Host? = null
    private var params: WindowManager.LayoutParams? = null
    private var listening = false
    private var closed = false
    private var lastTurn: Turn? = null
    /** Several orders in one breath answer one after another: the bubble waits for the last before going on. */
    private val settle = Runnable { lastTurn?.let(::answered) }
    private val finish = Runnable { close() }

    val open get() = host != null && !closed

    fun show() {
        if (host != null) return
        val view = Host(context) { cancel() }
        view.addView(ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
            setContent { HubTheme { OverlayPanel(ui, OverlayActions(cancel = ::cancel, send = ::sendNow, retry = ::listen, openLucia = { openLucia(ui.words) }, drag = ::drag)) } }
        })
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM; dimAmount = DIM; title = "Lucía" }
        if (runCatching { windows.addView(view, p) }.isFailure) { view.destroy(); return onClosed() }
        host = view; params = p
        main.post { ui.visible = true }
        listen()
    }

    private fun listen() {
        if (closed) return
        main.removeCallbacks(finish)
        voice.quiet()
        ui.phase = Phase.LISTENING; ui.words = ""; ui.answer = ""; ui.loudness = 0f
        listening = true
        ears.start(confirmCall = lucia.askingToCall, contactName = lucia.askingCallName,
            engines = com.zirakusa.gatewayhub.assistant.savedEngines(context, documents))
    }

    private fun heard(text: String, final: Boolean) {
        if (!listening || closed) return
        ui.words = text
        if (final) { listening = false; process(text) }
    }

    /** «Enviar»: what was heard so far, without waiting for the silence. */
    private fun sendNow() {
        val text = ui.words.trim()
        if (text.isBlank() || closed) return
        listening = false; ears.stop()
        process(text)
    }

    private fun process(text: String) {
        if (text.isBlank()) return close()
        ui.phase = Phase.PROCESSING; ui.loudness = 0f
        // A screenshot is of what is behind the bubble: it steps aside first.
        if (brain.commandFor(text).action == Action.SCREENSHOT) { hideNow(); main.postDelayed({ lucia.send(text, byVoice = true) }, HIDE_MS); return }
        lastTurn = null
        lucia.send(text, byVoice = true)
        // Nothing came back (Lucía was still busy): the bubble does not wait forever.
        main.postDelayed({ if (lastTurn == null && ui.phase == Phase.PROCESSING) close() }, WAIT_MS)
    }

    private fun answered(turn: Turn) {
        if (closed) return
        val text = Talk.text(turn.reply, context.resources)
        val next = OverlayRules.after(turn, brain.asking, lucia.askingToCall)
        if (next == Next.OPEN_LUCIA) return openLucia(turn.said)
        ui.answer = text
        ui.phase = if (next == Next.ERROR) Phase.ERROR else Phase.ANSWER
        val speak = prefs.voiceAnswers && host != null
        when (next) {
            Next.LISTEN_AGAIN -> if (speak) voice.say(text) { main.post(::listen) } else main.postDelayed(::listen, 900)
            Next.CLOSE -> {
                val delay = OverlayRules.closeDelay(text, turn.reply.say)
                if (host == null) return close()
                if (speak) voice.say(text) { main.postDelayed(finish, 600) }
                main.postDelayed(finish, if (speak) delay + SPEECH_MS else delay)
            }
            Next.ERROR -> if (speak) voice.say(text)
            Next.OPEN_LUCIA -> Unit
        }
    }

    private fun failed(code: Int) {
        listening = false
        ui.phase = Phase.ERROR
        ui.answer = context.getString(if (code == VoskEars.NO_MODEL) R.string.no_model else R.string.no_mic)
    }

    /** Opens Lucía's screen with these words (she has the permissions, the counting screen and the local model). */
    private fun openLucia(words: String) {
        close()
        AssistantActivity.handOver = words
        runCatching {
            context.startActivity(Intent(context, AssistantActivity::class.java).setAction(AssistantActivity.SAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun drag(dy: Float) {
        val view = host ?: return; val p = params ?: return
        val limit = OverlayRules.dragLimit(context.resources.displayMetrics.heightPixels)
        p.y = (p.y - dy.toInt()).coerceIn(0, limit)
        runCatching { windows.updateViewLayout(view, p) }
    }

    fun cancel() { ears.stop(); voice.quiet(); close() }

    /** Fades out, then removes the window and lets «Oye Lucía» listen again. */
    fun close() {
        if (closed) return
        closed = true; listening = false
        main.removeCallbacks(settle); main.removeCallbacks(finish)
        ears.stop()
        ui.visible = false
        main.postDelayed({ remove(); voice.close(); documents.closeAll(); onClosed() }, FADE_MS)
    }

    private fun hideNow() { ui.visible = false; remove() }

    private fun remove() {
        val view = host ?: return
        host = null
        runCatching { windows.removeViewImmediate(view) }
        view.destroy()
    }

    /** The window's root: gives Compose a lifecycle outside an activity and turns a touch outside into «Cancelar». */
    @SuppressLint("ViewConstructor")
    private class Host(context: Context, private val outside: () -> Unit) : FrameLayout(context), LifecycleOwner, SavedStateRegistryOwner,
        ViewModelStoreOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = saved.savedStateRegistry
        override val viewModelStore = ViewModelStore()

        init {
            saved.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            setViewTreeLifecycleOwner(this); setViewTreeSavedStateRegistryOwner(this); setViewTreeViewModelStoreOwner(this)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) { outside(); return true }
            return super.dispatchTouchEvent(event)
        }

        fun destroy() { registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY); viewModelStore.clear() }
    }

    private companion object {
        const val DIM = 0.45f
        const val FADE_MS = 260L
        const val HIDE_MS = 350L
        const val SETTLE_MS = 250L
        const val WAIT_MS = 15_000L
        const val SPEECH_MS = 4_000L
    }
}
