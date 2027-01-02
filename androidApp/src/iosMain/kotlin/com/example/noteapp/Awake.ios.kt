package com.example.noteapp

import platform.UIKit.UIApplication

internal actual fun keepAwake(on: Boolean) { UIApplication.sharedApplication.idleTimerDisabled = on }

internal actual val losesConnectionsWhenAway: Boolean get() = true
