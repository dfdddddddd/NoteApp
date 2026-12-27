package com.example.noteapp.sync

import androidx.compose.runtime.Composable
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What signing in needs next. */
sealed interface SignInStep {
    data object Done : SignInStep

    /** The person thought better of it. */
    data object Cancelled : SignInStep

    /** Something the person has to answer, shown by someone else: Google's sheet, or a browser. */
    data class Ask(val question: SignInQuestion) : SignInStep
}

/** What is put to somebody who signs in, and what came back. */
expect class SignInQuestion
expect class SignInAnswer

/** Shows a question, and gives [onAnswer] what came of it: null when the person thought better of it. */
@Composable
expect fun rememberSignInWindow(onAnswer: (SignInAnswer?) -> Unit): (SignInQuestion) -> Unit

/** A service notes can be kept with: who is signed in to it, and its files. A NAS will be one more. */
interface CloudProvider {
    val service: CloudService

    /** False when this build was made without what the service wants to know the app by. */
    val isAvailable: Boolean get() = true
    val user: StateFlow<CloudUser?>

    /** Throws a `SyncProblem` when it does not work out. */
    suspend fun signIn(): SignInStep

    /** After [SignInStep.Ask]. False when the person thought better of it. */
    suspend fun finishSignIn(answer: SignInAnswer?): Boolean

    /** The notes stay, here and there. */
    suspend fun signOut()

    fun storage(): SyncStorage
}

/** Every service there is, in the order they are offered. */
class CloudProviders(val all: List<CloudProvider>)

/** Signed in, but without letting the app keep its files there. */
class NotAllowed : IllegalStateException("not allowed to keep files")

/** Google or Microsoft does not know this app: the one-time registration has not been done. */
class AppNotRegistered : IllegalStateException("this build is not registered with the service")

class NoBrowser : IllegalStateException("no browser to sign in with")
