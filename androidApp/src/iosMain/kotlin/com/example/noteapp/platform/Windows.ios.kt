package com.example.noteapp.platform

import platform.UIKit.UIDevice
import platform.UIKit.UIModalPresentationPopover
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake

/** The app's own screen, on which the system's windows are shown. */
internal object AppScreen {
    var root: UIViewController? = null

    /** Whatever is on top now: a window of the system may have opened another. */
    val top: UIViewController? get() {
        var now = root ?: return null
        while (true) now = now.presentedViewController?.takeIf { !it.isBeingDismissed() } ?: return now
    }

    /** An iPad wants to know where a small window points to: here to nothing, from the middle of the screen. */
    @OptIn(ExperimentalForeignApi::class)
    fun show(window: UIViewController, small: Boolean = false): Boolean {
        val below = top ?: return false
        if (small && UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) {
            window.modalPresentationStyle = UIModalPresentationPopover
            window.popoverPresentationController?.apply {
                sourceView = below.view
                sourceRect = below.view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, 1.0, 1.0) }
                permittedArrowDirections = 0u
            }
        }
        below.presentViewController(window, animated = true, completion = null)
        return true
    }
}

/** The system does not hold on to those it reports to; so they are held here until they have been told. */
internal object Listeners {
    private val held = mutableSetOf<Any>()
    fun hold(listener: Any) { held += listener }
    fun letGo(listener: Any) { held -= listener }
}
