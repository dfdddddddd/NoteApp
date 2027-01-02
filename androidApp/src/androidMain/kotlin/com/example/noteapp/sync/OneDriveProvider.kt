package com.example.noteapp.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudAccess
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.OneDriveStorage
import io.ktor.client.HttpClient
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenResponse
import okio.FileSystem
import okio.Path

/**
 * OneDrive, signed in to in the browser: the app never sees the password.
 *
 * [clientId] is what Microsoft knows the app by. It is not a secret, but it is whoever registered
 * it that answers for it, so it comes from `config/app-config.properties` and not from the repository.
 */
class OneDriveProvider(
    private val context: Context,
    private val clientId: String,
    private val client: HttpClient,
    private val fileSystem: FileSystem,
    private val privateRoot: Path,
    /** Something to tell this sign-in from another one to the same service: see [CloudProviders.backup]. */
    private val purpose: String = "",
    private val box: SecretBox = SecretBox(),
) : CloudProvider, CloudAccess {
    private val signedIn = SignedIn(context, "onedrive$purpose")
    override val service = CloudService.ONEDRIVE
    override val isAvailable: Boolean get() = clientId.isNotBlank()
    override val user: StateFlow<CloudUser?> = signedIn.user

    private val stored = context.getSharedPreferences("cloud-tokens", Context.MODE_PRIVATE)
    private val browser by lazy { AuthorizationService(context) }
    private val key = "onedrive$purpose"
    private var state: AuthState? = null

    private fun state(): AuthState? = state
        ?: stored.getString(key, null)?.let(box::open)?.let { runCatching { AuthState.jsonDeserialize(it) }.getOrNull() }?.also { state = it }

    private fun keep(changed: AuthState?) {
        state = changed
        stored.edit().putString(key, changed?.let { box.close(it.jsonSerializeString()) }).apply()
    }

    override suspend fun signIn(): SignInStep {
        val request = AuthorizationRequest.Builder(SERVER, clientId, ResponseTypeValues.CODE, Uri.parse("${context.packageName}://oauth"))
            .setScopes(OneDriveStorage.SCOPES)
            .setPrompt("select_account")
            .build()
        return try {
            SignInStep.Ask(SignInQuestion(intent = browser.getAuthorizationRequestIntent(request)))
        } catch (_: android.content.ActivityNotFoundException) {
            throw NoBrowser()
        }
    }

    override suspend fun finishSignIn(answer: Intent?): Boolean {
        val failure = answer?.let(AuthorizationException::fromIntent)
        if (answer == null || failure == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW ||
            failure == AuthorizationException.AuthorizationRequestErrors.ACCESS_DENIED
        ) return false
        val response = AuthorizationResponse.fromIntent(answer) ?: throw explained(failure)
        val fresh = AuthState(response, failure)
        val token = suspendCancellableCoroutine<TokenResponse> { waiting ->
            browser.performTokenRequest(response.createTokenExchangeRequest()) { token, problem ->
                if (token != null) waiting.resume(token) else waiting.resumeWithException(explained(problem))
            }
        }
        fresh.update(token, null)
        keep(fresh)
        signedIn.set((storage() as OneDriveStorage).user())
        return true
    }

    override suspend fun token(refresh: Boolean): String {
        val state = state() ?: throw SyncProblem.SignInNeeded()
        if (refresh) state.needsTokenRefresh = true
        val token = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<String> { waiting ->
                state.performActionWithFreshTokens(browser) { token, _, problem ->
                    if (token != null) waiting.resume(token) else waiting.resumeWithException(explained(problem))
                }
            }
        }
        // Microsoft hands out a new refresh token each time, and the old one runs out.
        keep(state)
        return token
    }

    override suspend fun signOut() {
        keep(null)
        signedIn.set(null)
    }

    override fun storage(): SyncStorage = OneDriveStorage(client, this, fileSystem, privateRoot / "onedrive$purpose-index.json")

    private fun explained(problem: AuthorizationException?): Exception = when {
        problem == null -> SyncProblem.SignInNeeded()
        problem == AuthorizationException.GeneralErrors.NETWORK_ERROR || problem.cause is java.io.IOException -> SyncProblem.Offline(problem)
        problem.type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR && problem.error == "invalid_grant" -> SyncProblem.SignInNeeded(cause = problem)
        problem.error == "unauthorized_client" || problem.error == "invalid_client" -> AppNotRegistered()
        else -> SyncProblem.Refused("onedrive: ${problem.error ?: problem.code} ${problem.errorDescription.orEmpty()}".trim())
    }

    private companion object {
        /** `consumers`: an app folder of its own is something only personal accounts have. */
        val SERVER = AuthorizationServiceConfiguration(
            Uri.parse("https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize"),
            Uri.parse("https://login.microsoftonline.com/consumers/oauth2/v2.0/token"),
        )
    }
}
