package com.example.data

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.ActionCodeSettings
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

private const val EMAIL_LINK_PREFS = "highway_eye_email_auth"
private const val KEY_PENDING_EMAIL = "pending_sign_in_email"
private val AUTH_EMAIL_REGEX = Regex("^[a-zA-Z0-9.!#\$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+$")

object PendingEmailLinkStore {
    fun savePendingEmail(context: Context, email: String) {
        val clean = email.trim().lowercase(Locale.US)
        if (clean.isBlank()) return
        context.getSharedPreferences(EMAIL_LINK_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_EMAIL, clean)
            .apply()
    }

    fun getPendingEmail(context: Context): String {
        return context.getSharedPreferences(EMAIL_LINK_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PENDING_EMAIL, "")
            .orEmpty()
            .trim()
            .lowercase(Locale.US)
    }

    fun clearPendingEmail(context: Context) {
        context.getSharedPreferences(EMAIL_LINK_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_EMAIL)
            .apply()
    }
}

fun isValidMailLoginEmail(rawEmail: String): Boolean {
    val clean = rawEmail.trim().lowercase(Locale.US)
    return clean.length in 5..150 && !clean.contains("..") && AUTH_EMAIL_REGEX.matches(clean)
}

fun isSignInEmailLinkCandidate(rawLink: String?): Boolean {
    val trimmed = rawLink?.trim().orEmpty()
    if (trimmed.isBlank()) return false
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
    val mode = uri.getQueryParameter("mode").orEmpty()
    val oobCode = uri.getQueryParameter("oobCode").orEmpty()
    if (mode.equals("signIn", ignoreCase = true) && oobCode.isNotBlank()) return true
    return runCatching { Firebase.auth.isSignInWithEmailLink(trimmed) }.getOrDefault(false)
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit
) {
    if (FirebaseApp.getApps(context).isEmpty()) {
        onUnauthenticated()
        return
    }
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit
) {
    val activity = context as? Activity
    if (activity == null) {
        onAuthError("Unable to launch Google Sign-In from non-activity context.")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found.")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned by Credential Manager.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
        }
    }
}

fun sendEmailSignInLink(
    context: Context,
    email: String,
    scope: CoroutineScope,
    onSent: (String) -> Unit,
    onError: (String) -> Unit
) {
    val cleanEmail = email.trim().lowercase(Locale.US)
    if (!isValidMailLoginEmail(cleanEmail)) {
        onError("Enter a valid email address for Mail Login.")
        return
    }
    scope.launch {
        try {
            val settings = ActionCodeSettings.newBuilder()
                .setUrl("${DomainAppLinkRouter.PRIMARY_HTTPS_URL}/auth/email-link")
                .setHandleCodeInApp(true)
                .setAndroidPackageName(context.packageName, true, null)
                .build()
            Firebase.auth.sendSignInLinkToEmail(cleanEmail, settings).await()
            PendingEmailLinkStore.savePendingEmail(context, cleanEmail)
            onSent(cleanEmail)
        } catch (e: Exception) {
            Log.e("Auth", "Failed to send email sign-in link", e)
            onError(
                e.localizedMessage
                    ?: "Unable to send Mail Login link. Ensure Email-Link sign-in is enabled in Firebase Authentication."
            )
        }
    }
}

fun completeEmailLinkSignIn(
    context: Context,
    emailLink: String,
    emailOverride: String?,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onNeedsEmail: () -> Unit,
    onAuthError: (String) -> Unit
) {
    val trimmedLink = emailLink.trim()
    if (!isSignInEmailLinkCandidate(trimmedLink)) {
        onAuthError("This URL is not a valid Firebase Mail Login link.")
        return
    }
    val resolvedEmail = emailOverride?.trim()?.lowercase(Locale.US)
        ?.takeIf { isValidMailLoginEmail(it) }
        ?: PendingEmailLinkStore.getPendingEmail(context).takeIf { isValidMailLoginEmail(it) }

    if (resolvedEmail == null) {
        onNeedsEmail()
        return
    }

    scope.launch {
        try {
            Firebase.auth.signInWithEmailLink(resolvedEmail, trimmedLink).await()
            PendingEmailLinkStore.clearPendingEmail(context)
            onAuthSuccess()
        } catch (e: Exception) {
            Log.e("Auth", "Email-link sign-in failed", e)
            onAuthError(e.localizedMessage ?: "Mail Login link expired or invalid. Request a new link.")
        }
    }
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
