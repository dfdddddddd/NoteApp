@file:OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class, ExperimentalObjCName::class)

package com.example.noteapp.ui.note.ink

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerEvent
import com.example.noteapp.platform.Listeners
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIEvent
import platform.UIKit.UIPencilInteraction
import platform.UIKit.UIPencilInteractionDelegateProtocol
import platform.UIKit.UIPencilInteractionPhase
import platform.UIKit.UIPencilInteractionSqueeze
import platform.UIKit.UIPencilInteractionTap
import platform.UIKit.UITouch
import platform.UIKit.UITouchTypePencil
import platform.UIKit.UIView
import platform.UIKit.addInteraction
import platform.darwin.NSObject

/**
 * An Apple Pencil is read 240 times a second, and the screen drawn at most 120 times: the samples in between come
 * along with the next one ("coalesced"). They say how hard the pen was pressed and how it was held each time.
 */
internal actual fun PointerEvent.penSamples(): List<PenSample>? {
    val event = nativeEvent as? UIEvent ?: return null
    val touch = event.allTouches?.firstOrNull { (it as UITouch).type == UITouchTypePencil } as? UITouch ?: return null
    val view = touch.view ?: return null
    val scale = view.window?.screen?.scale ?: return null
    pencilAt = touch.locationInView(null).useContents { x to y }
    // Compose goes by this one; the others are measured from it.
    val (x, y) = touch.locationInView(view).useContents { x to y }
    val all = event.coalescedTouchesForTouch(touch).orEmpty().map { it as UITouch }.ifEmpty { listOf(touch) }
    return all.map { sample ->
        val (px, py) = sample.preciseLocationInView(view).useContents { this.x to this.y }
        PenSample(
            dx = ((px - x) * scale).toFloat(), dy = ((py - y) * scale).toFloat(),
            pressure = pressureOf(sample.force, sample.maximumPossibleForce),
            tilt = tiltOf(sample.altitudeAngle), orientation = orientationOf(sample.azimuthAngleInView(view)),
            before = ((touch.timestamp - sample.timestamp) * 1000).toLong().coerceAtLeast(0),
        )
    }
}

/** A tap on the side of a Pencil of the second kind or a Pencil Pro, or a squeeze of a Pencil Pro. */
private class PencilTaps : NSObject(), UIPencilInteractionDelegateProtocol {
    private fun say(action: Int) { PenTaps.all.tryEmit(action) }

    override fun pencilInteraction(interaction: UIPencilInteraction, didReceiveTap: UIPencilInteractionTap) = say(Pointers.ACTION_PEN_TAPPED)

    override fun pencilInteraction(interaction: UIPencilInteraction, didReceiveSqueeze: UIPencilInteractionSqueeze) = when (didReceiveSqueeze.phase) {
        UIPencilInteractionPhase.UIPencilInteractionPhaseBegan -> say(Pointers.ACTION_PEN_SQUEEZED)
        UIPencilInteractionPhase.UIPencilInteractionPhaseEnded -> say(Pointers.ACTION_PEN_LET_GO)
        UIPencilInteractionPhase.UIPencilInteractionPhaseCancelled -> say(Pointers.ACTION_PEN_SQUEEZE_LOST)
        else -> Unit
    }

    /** What iPads before iPadOS 17.5 call instead of the first. */
    override fun pencilInteractionDidTap(interaction: UIPencilInteraction) = say(Pointers.ACTION_PEN_TAPPED)
}

/**
 * Lets a Pencil Pro be felt. In Swift, under `iosApp`: only there can the app ask whether this iPad is new enough to
 * know of it, and still start on one that is not.
 */
@ObjCName("PencilVibration", exact = true)
interface PencilVibration {
    /** @param x where the Pencil is on [view], which is how the system knows what is to vibrate. */
    fun shapeSnapped(view: UIView, x: Double, y: Double)
}

/** Where the Pencil was last, in the window. */
private var pencilAt: Pair<Double, Double>? = null

fun listenToPencil(view: UIView, vibration: PencilVibration) {
    val listener = PencilTaps().also(Listeners::hold)
    view.addInteraction(UIPencilInteraction().apply { delegate = listener })
    // Left during a squeeze, the app does not hear of its end, and would erase from then on.
    Listeners.hold(NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) {
        PenTaps.all.tryEmit(Pointers.ACTION_PEN_SQUEEZE_LOST)
    })
    PenFeel.shapeSnapped = { pencilAt?.let { (x, y) -> vibration.shapeSnapped(view, x, y) } }
}
