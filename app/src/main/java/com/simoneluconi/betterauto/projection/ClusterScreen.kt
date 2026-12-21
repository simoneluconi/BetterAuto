package com.simoneluconi.betterauto.projection

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.car.Viewport
import com.simoneluconi.betterauto.ui.cluster.ClusterContent

/**
 * The instrument cluster's own screen, when the car offers one as a second video sink: a private virtual display of
 * its own size and density, drawing [ClusterContent] into the cluster encoder's surface. Nothing on it takes input.
 * All UI work runs on the main thread.
 */
class ClusterScreen(override val context: Context) : CarScreen {
    private val main = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: ClusterPresentation? = null

    @Volatile
    private var lastDrawAt = 0L

    /**
     * The map stopped moving: the encoder is asked for a keyframe at once, so still text is coded sharp again within
     * [STILL_MS] instead of at the next periodic keyframe; at most once per [STILL_GAP_MS].
     */
    private var stillAction: (() -> Unit)? = null
    private var lastStillAt = 0L
    private val still = Runnable {
        val now = SystemClock.uptimeMillis()
        if (now - lastStillAt < STILL_GAP_MS) return@Runnable
        lastStillAt = now
        stillAction?.invoke()
    }

    override fun onStill(action: () -> Unit) {
        main.post { stillAction = action }
    }

    override fun start(surface: Surface, width: Int, height: Int, densityDpi: Int, viewport: Viewport) {
        main.post {
            try {
                val display = context.getSystemService(DisplayManager::class.java)
                    .createVirtualDisplay("BetterAuto cluster", width, height, densityDpi, surface, 0)
                virtualDisplay = display
                presentation = ClusterPresentation(context, display.display, viewport).also {
                    it.show()
                    lastDrawAt = 0L
                    it.window?.decorView?.viewTreeObserver?.addOnDrawListener {
                        lastDrawAt = SystemClock.uptimeMillis()
                        main.removeCallbacks(still)
                        main.postDelayed(still, STILL_MS)
                    }
                }
                EventLog.log("Cluster screen started: ${width}x$height @ $densityDpi dpi, shown ${viewport.width}x${viewport.height} at ${viewport.left},${viewport.top}")
            } catch (e: Exception) {
                EventLog.log("Cluster screen failed: $e")
            }
        }
    }

    override fun stop() {
        main.post {
            main.removeCallbacks(still)
            presentation?.dismiss()
            presentation = null
            virtualDisplay?.release()
            virtualDisplay = null
        }
    }

    override fun setActive(active: Boolean) {
        main.post {
            val target = presentation ?: return@post
            target.setActive(active)
            if (active) target.window?.decorView?.invalidate()
        }
    }

    override fun redraw() {
        main.post { presentation?.window?.decorView?.invalidate() }
    }

    override fun describe(): String {
        val drew = lastDrawAt.takeIf { it != 0L }?.let { "${SystemClock.uptimeMillis() - it} ms ago" } ?: "not yet"
        return "cluster display ${if (virtualDisplay != null) "on" else "none"}, " +
            "${if (presentation?.isShowing == true) "shown" else "not shown"}, last drew $drew"
    }

    private companion object {
        /** No new picture for this long: the map is still. */
        const val STILL_MS = 400L

        /** The encoder's own keyframes come every 2 s: more often than this would only cost the link. */
        const val STILL_GAP_MS = 1_500L
    }
}

/** [ClusterContent] on the cluster's virtual display; a Presentation is a Dialog, so it gets its own lifecycle for Compose. */
private class ClusterPresentation(context: Context, display: Display, private val viewport: Viewport) :
    Presentation(context, display, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen),
    LifecycleOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        setContentView(ComposeView(context).apply { setContent { ClusterContent(viewport) } })
    }

    override fun onStart() {
        super.onStart()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onStop() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onStop()
    }

    /** Stopped while the car shows its own picture there: Compose's frame clock follows the lifecycle. */
    fun setActive(active: Boolean) {
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) return
        lifecycleRegistry.currentState = if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
    }
}
