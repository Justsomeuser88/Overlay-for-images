package com.example.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val AUTH_TAG = "Auth"
private const val AUTO_SIGN_IN_TIMEOUT_MS = 3_500L
private const val INSTANT_CANCEL_THRESHOLD_MS = 1_200L

/**
 * Safely checks whether the default FirebaseApp is initialized without throwing
 * IllegalStateException (e.g. when built without google-services.json).
 */
fun isFirebaseInitialized(context: Context): Boolean {
    return runCatching {
        if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
            true
        } else {
            FirebaseApp.initializeApp(context.applicationContext) != null
        }
    }.getOrDefault(false)
}

fun safeFirebaseAuth(context: Context): FirebaseAuth? {
    if (!isFirebaseInitialized(context)) return null
    return runCatching { Firebase.auth }.getOrNull()
}

fun safeCurrentFirebaseUser(context: Context): FirebaseUser? =
    safeFirebaseAuth(context)?.currentUser

fun safeAuthStateFlow(context: Context): Flow<FirebaseUser?> {
    val auth = safeFirebaseAuth(context) ?: return flowOf(null)
    return auth.authStateFlow()
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun resolveDefaultWebClientId(context: Context): String? {
    val packagesToCheck = linkedSetOf(context.packageName, "com.example")
    for (pkg in packagesToCheck) {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", pkg)
        if (resId != 0) {
            val value = runCatching { context.getString(resId) }.getOrNull()
            if (!value.isNullOrBlank()) return value
        }
    }
    return null
}

private suspend fun exchangeCredentialWithFirebase(
    auth: FirebaseAuth,
    cred: androidx.credentials.Credential
): Boolean {
    if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        auth.signInWithCredential(
            GoogleAuthProvider.getCredential(token, null)
        ).await()
        return true
    }
    return false
}

/**
 * Browser-based Google OAuth flow via Firebase Auth (Chrome Custom Tabs).
 * Used automatically if Play Services Credential Manager fails or aborts silently
 * on Android 14-17 devices, or when tapped directly as a fallback.
 */
private suspend fun signInWithGoogleViaFirebaseBrowser(
    activity: Activity,
    auth: FirebaseAuth
) {
    val pending = auth.pendingAuthResult
    if (pending != null) {
        pending.await()
        return
    }
    val provider = OAuthProvider.newBuilder("google.com")
        .addCustomParameter("prompt", "select_account")
        .build()
    auth.startActivityForSignInWithProvider(activity, provider).await()
}

/**
 * Recovers any in-flight Firebase Auth browser sign-in if Android recreated the Activity
 * while Chrome Custom Tabs was open.
 */
fun checkPendingBrowserSignIn(
    context: Context,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
) {
    val auth = safeFirebaseAuth(context) ?: return
    val pending = auth.pendingAuthResult ?: return
    scope.launch {
        try {
            pending.await()
            onAuthSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(AUTH_TAG, "Pending browser sign-in did not complete: ${e.message}", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In did not complete. Please try again.")
        }
    }
}

// 1. Silent Auto-Sign-In on Startup (single GetGoogleIdOption per request, bounded timeout)
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
): Job? {
    val auth = safeFirebaseAuth(context)
    if (auth == null) {
        onUnauthenticated()
        return null
    }
    if (auth.currentUser != null) {
        onAuthSuccess()
        return null
    }
    val clientId = resolveDefaultWebClientId(context)
    if (clientId == null) {
        onUnauthenticated()
        return null
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    return scope.launch {
        try {
            val activityContext = context.findActivity() ?: context
            val response = withTimeoutOrNull(AUTO_SIGN_IN_TIMEOUT_MS) {
                credentialManager.getCredential(activityContext, request)
            }
            if (response != null && exchangeCredentialWithFirebase(auth, response.credential)) {
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

// 2. Interactive Google Sign-In:
//    Tier 1: Jetpack Credential Manager (single GetSignInWithGoogleOption)
//    Tier 2: Jetpack Credential Manager (single GetGoogleIdOption, filterByAuthorizedAccounts = false)
//    Tier 3: Firebase Auth Google OAuth browser flow (guarantees sign-in even if Play Services
//            Credential Manager aborts silently on Android 14-17 or mismatched SHA-1 builds)
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val auth = safeFirebaseAuth(context)
    if (auth == null) {
        onAuthError("Firebase is not configured in this build. Make sure app/google-services.json is included.")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to open Google Sign-In window. Please reopen the app and try again.")
        return
    }

    val clientId = resolveDefaultWebClientId(context)

    scope.launch {
        if (clientId == null) {
            // Even if default_web_client_id is absent, Firebase Browser OAuth can still sign in via google.com
            try {
                signInWithGoogleViaFirebaseBrowser(activity, auth)
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AUTH_TAG, "Browser Google Sign-In failed (no web client ID)", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed. Please check your internet connection.")
            }
            return@launch
        }

        var shouldFallbackToBrowser = false
        var tryGoogleIdOptionFallback = false
        var lastErrorMessage: String? = null

        // Tier 1: Primary GetSignInWithGoogleOption (exactly 1 option per GetCredentialRequest)
        val tier1StartMs = SystemClock.elapsedRealtime()
        try {
            val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build()
            val cred = credentialManager.getCredential(activity, request).credential
            if (exchangeCredentialWithFirebase(auth, cred)) {
                onAuthSuccess()
                return@launch
            } else {
                lastErrorMessage = "Unexpected credential type received."
                shouldFallbackToBrowser = true
            }
        } catch (e: GetCredentialCancellationException) {
            val elapsedMs = SystemClock.elapsedRealtime() - tier1StartMs
            Log.w(AUTH_TAG, "Google Sign-In flow cancelled or dismissed (${elapsedMs}ms): ${e.message}", e)
            // On Android 14-17, Play Services configuration/SHA-1 rejections often abort instantly
            // (< 1.2s) as GetCredentialCancellationException without ever showing the picker.
            if (elapsedMs < INSTANT_CANCEL_THRESHOLD_MS) {
                tryGoogleIdOptionFallback = true
                shouldFallbackToBrowser = true
            } else {
                onAuthCancelled()
                return@launch
            }
        } catch (e: NoCredentialException) {
            Log.w(AUTH_TAG, "GetSignInWithGoogleOption returned NoCredentialException: ${e.message}", e)
            lastErrorMessage = e.localizedMessage
            tryGoogleIdOptionFallback = true
            shouldFallbackToBrowser = true
        } catch (e: GetCredentialException) {
            Log.w(AUTH_TAG, "GetSignInWithGoogleOption failed (${e.javaClass.simpleName}): ${e.message}", e)
            lastErrorMessage = e.localizedMessage
            tryGoogleIdOptionFallback = true
            shouldFallbackToBrowser = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Unexpected error during GetSignInWithGoogleOption", e)
            lastErrorMessage = e.localizedMessage
            shouldFallbackToBrowser = true
        }

        // Tier 2: Separate single-option GetGoogleIdOption (all accounts) for OEM/Play Services quirks
        if (tryGoogleIdOptionFallback) {
            val tier2StartMs = SystemClock.elapsedRealtime()
            try {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()
                val cred = credentialManager.getCredential(activity, request).credential
                if (exchangeCredentialWithFirebase(auth, cred)) {
                    onAuthSuccess()
                    return@launch
                }
            } catch (e: GetCredentialCancellationException) {
                val elapsedMs = SystemClock.elapsedRealtime() - tier2StartMs
                Log.w(AUTH_TAG, "Fallback GetGoogleIdOption cancelled (${elapsedMs}ms): ${e.message}", e)
                if (elapsedMs >= INSTANT_CANCEL_THRESHOLD_MS) {
                    onAuthCancelled()
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Fallback GetGoogleIdOption failed: ${e.message}", e)
                if (lastErrorMessage.isNullOrBlank()) {
                    lastErrorMessage = e.localizedMessage
                }
            }
        }

        // Tier 3: Firebase Auth Browser Google Sign-In fallback (works across all Android versions & builds)
        if (shouldFallbackToBrowser) {
            try {
                Log.i(AUTH_TAG, "Falling back to Firebase Browser Google Sign-In flow")
                signInWithGoogleViaFirebaseBrowser(activity, auth)
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AUTH_TAG, "Browser Google Sign-In fallback failed", e)
                val msg = e.localizedMessage
                    ?: lastErrorMessage
                    ?: "Google Sign-In failed. Please check your internet connection and try again."
                onAuthError(msg)
            }
        }
    }
}

// 2b. Direct Browser Google Sign-In button option (for users who prefer or need browser auth)
fun onGoogleBrowserSignInClicked(
    context: Context,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope
) {
    val auth = safeFirebaseAuth(context)
    if (auth == null) {
        onAuthError("Firebase is not configured in this build. Make sure app/google-services.json is included.")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to open browser sign-in window. Please reopen the app and try again.")
        return
    }

    scope.launch {
        try {
            signInWithGoogleViaFirebaseBrowser(activity, auth)
            onAuthSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Direct Browser Google Sign-In failed", e)
            onAuthError(
                e.localizedMessage
                    ?: "Google Sign-In in browser was cancelled or failed. Please try again."
            )
        }
    }
}

// 3. Safe NonCancellable Sign-Out Flow
fun signOutGoogleAccount(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    beforeFirebaseSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                beforeFirebaseSignOut()
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Pre-sign-out cleanup warning: ${e.message}")
            }
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                safeFirebaseAuth(context)?.signOut()
                onSignOutComplete()
            }
        }
    }
}
