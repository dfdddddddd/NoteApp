package com.example.noteapp.di

import kotlinx.coroutines.CoroutineScope
import org.koin.mp.KoinPlatform

/** Wrapper so a plain [CoroutineScope] can be resolved unambiguously by type. */
class AppTeardownScope(val scope: CoroutineScope)

/**
 * Resolves a dependency outside a composable or an injected constructor.
 *
 * Used by the app's window and by view-model factories. Kept to this one helper so dependency lookup
 * stays visible at the edges instead of spreading service-locator calls through the UI.
 */
inline fun <reified T : Any> inject(): T = KoinPlatform.getKoin().get()

/** The same for something not every platform has. */
inline fun <reified T : Any> injectOrNull(): T? = KoinPlatform.getKoin().getOrNull()
