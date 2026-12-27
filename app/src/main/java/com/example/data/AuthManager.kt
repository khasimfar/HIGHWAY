package com.example.data

import android.app.Activity
import android.content.Context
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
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

private const val AMC_LOGIN_DOMAIN = "amc.anamnetworks.com"

/**
 * Resolves either a full email address or an Admin-created AMC Login ID
 * (e.g. "amc_ramesh" -> "amc_ramesh@amc.anamnetworks.com").
 */
fun resolveAuthEmail(rawInput: String): String {
    val trimmed = rawInput.trim().lowercase(Locale.US)
    if (trimmed.isEmpty()) return ""
    return if (trimmed.contains("@")) {
        trimmed
    } else {
        val cleaned = trimmed.replace(Regex("[^a-z0-9_-]"), "")
        if (cleaned.isEmpty()) "" else "$cleaned@$AMC_LOGIN_DOMAIN"
    }
}

fun isAmcSyntheticEmail(email: String?): Boolean =
    email?.trim()?.lowercase(Locale.US)?.endsWith("@$AMC_LOGIN_DOMAIN") == true

fun mapFirebaseAuthError(error: Throwable?, fallback: String): String {
    val code = (error as? FirebaseAuthException)?.errorCode ?: ""
    return when (code) {
        "ERROR_OPERATION_NOT_ALLOWED" ->
            "Email/Password sign-in is disabled in Firebase Console. Enable Build -> Authentication -> Sign-in method -> Email/Password."
        "ERROR_CONFIGURATION_NOT_FOUND" ->
            "Firebase Authentication is not configured for this project yet."
        "ERROR_INVALID_EMAIL" ->
            "Please enter a valid email address or AMC Login ID."
        "ERROR_EMAIL_ALREADY_IN_USE" ->
            "This email address is already registered. Please tap Sign In instead."
        "ERROR_WEAK_PASSWORD" ->
            "Password is too weak. Please use at least 6 characters."
        "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" ->
            "Invalid email/AMC Login ID or password. Please double-check and try again."
        "ERROR_USER_NOT_FOUND" ->
            "No account found with this email or AMC Login ID. Tap Create Account to register."
        "ERROR_USER_DISABLED" ->
            "This account has been disabled. Please contact admin@anamnetworks.com."
        "ERROR_TOO_MANY_REQUESTS" ->
            "Too many attempts. Please wait a few minutes and try again."
        "ERROR_NETWORK_REQUEST_FAILED" ->
            "Network error. Check your internet connection and try again."
        else -> error?.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
    }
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

fun signInWithEmailPassword(
    rawEmailOrId: String,
    password: String,
    scope: CoroutineScope,
    onAuthSuccess: (FirebaseUser) -> Unit,
    onAuthError: (String) -> Unit
) {
    val email = resolveAuthEmail(rawEmailOrId)
    if (email.isEmpty()) {
        onAuthError("Please enter your email address or AMC Login ID.")
        return
    }
    if (password.isEmpty()) {
        onAuthError("Please enter your password.")
        return
    }
    scope.launch {
        try {
            val result = Firebase.auth.signInWithEmailAndPassword(email, password).await()
            val user = result.user ?: Firebase.auth.currentUser
            if (user != null) {
                onAuthSuccess(user)
            } else {
                onAuthError("Sign-in did not return an active account.")
            }
        } catch (e: Exception) {
            Log.e("Auth", "Email sign-in failed", e)
            onAuthError(mapFirebaseAuthError(e, "Authentication failed. Please try again."))
        }
    }
}

fun createAccountWithEmailPassword(
    rawEmail: String,
    password: String,
    scope: CoroutineScope,
    onAuthSuccess: (FirebaseUser) -> Unit,
    onAuthError: (String) -> Unit
) {
    val email = rawEmail.trim().lowercase(Locale.US)
    if (email.isEmpty() || !email.contains("@")) {
        onAuthError("Please enter a valid email address to create a new account.")
        return
    }
    if (password.length < 6) {
        onAuthError("Password must be at least 6 characters long.")
        return
    }
    scope.launch {
        try {
            val result = Firebase.auth.createUserWithEmailAndPassword(email, password).await()
            val user = result.user ?: Firebase.auth.currentUser
            if (user != null) {
                onAuthSuccess(user)
            } else {
                onAuthError("Account creation did not return an active session.")
            }
        } catch (e: Exception) {
            Log.e("Auth", "Email sign-up failed", e)
            onAuthError(mapFirebaseAuthError(e, "Unable to create account. Please try again."))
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
