package com.example.noteapp.sync

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudAccess
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.DriveStorage
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import okio.FileSystem
import okio.Path

/**
 * Google Drive, signed in to through the Google account that is on the device.
 *
 * There is no key and no secret: Google knows the app by its package name and by the certificate it
 * is signed with, which have to be registered once. See docs/SYNC-SETUP.md.
 */
class GoogleDriveProvider(
    private val context: Context,
    private val client: HttpClient,
    private val fileSystem: FileSystem,
    private val privateRoot: Path,
    /** Something to tell this sign-in from another one to the same service: see [CloudProviders.backup]. */
    private val purpose: String = "",
) : CloudProvider, CloudAccess {
    private val signedIn = SignedIn(context, "google$purpose")
    override val service = CloudService.GOOGLE_DRIVE
    override val user: StateFlow<CloudUser?> = signedIn.user

    @Volatile private var token: String? = null

    private val authorization by lazy { Identity.getAuthorizationClient(context) }

    private suspend fun authorize(account: CloudUser?): AuthorizationResult = explained {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DriveStorage.SCOPE)))
        // Without this a tablet with two accounts could go on with the other one.
        if (account != null && '@' in account.label) request.setAccount(Account(account.label, GOOGLE_ACCOUNT))
        // Signing in anew: the person may mean another account than last time.
        if (account == null) request.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        authorization.authorize(request.build()).await()
    }

    override suspend fun token(refresh: Boolean): String {
        token?.let { old ->
            if (!refresh) return old
            explained { authorization.clearToken(ClearTokenRequest.builder().setToken(old).build()).await() }
        }
        val result = authorize(signedIn.user.value)
        if (result.hasResolution()) throw SyncProblem.SignInNeeded()
        return (result.accessToken ?: throw SyncProblem.SignInNeeded()).also { token = it }
    }

    override suspend fun signIn(): SignInStep {
        token = null
        val result = authorize(null)
        if (result.hasResolution()) return SignInStep.Ask(SignInQuestion(sender = result.pendingIntent!!.intentSender))
        welcome(result)
        return SignInStep.Done
    }

    override suspend fun finishSignIn(answer: Intent?): Boolean {
        val result = try {
            explained { authorization.getAuthorizationResultFromIntent(answer ?: return false) }
        } catch (_: SyncProblem.SignInNeeded) {
            return false
        }
        welcome(result)
        return true
    }

    private suspend fun welcome(result: AuthorizationResult) {
        // The person can untick the box that lets the app keep files, and still press Continue.
        if (DriveStorage.SCOPE !in result.grantedScopes) throw NotAllowed()
        token = result.accessToken
        signedIn.set((storage() as DriveStorage).user())
    }

    override suspend fun signOut() {
        token = null
        signedIn.set(null)
    }

    override fun storage(): SyncStorage = DriveStorage(client, this, fileSystem, privateRoot / "drive$purpose-index.json")

    private inline fun <T> explained(block: () -> T): T = try {
        block()
    } catch (failure: ApiException) {
        throw when (failure.statusCode) {
            CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT, CommonStatusCodes.INTERRUPTED -> SyncProblem.Offline(failure)
            CommonStatusCodes.CANCELED, CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.RESOLUTION_REQUIRED, SIGN_IN_CANCELLED ->
                SyncProblem.SignInNeeded(cause = failure)
            CommonStatusCodes.DEVELOPER_ERROR -> AppNotRegistered()
            else -> SyncProblem.Refused("google: ${CommonStatusCodes.getStatusCodeString(failure.statusCode)}")
        }
    }

    private companion object {
        const val GOOGLE_ACCOUNT = "com.google"
        const val SIGN_IN_CANCELLED = 12501
    }
}
