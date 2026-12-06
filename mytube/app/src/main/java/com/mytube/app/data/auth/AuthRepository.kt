package com.mytube.app.data.auth

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.mytube.app.BuildConfig
import com.mytube.app.data.library.UserSession
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AuthState {
    /** The app was built without google-services.json: no accounts, library stays on the device. */
    data object Unavailable : AuthState
    data object SignedOut : AuthState
    data class NeedsVerification(val email: String) : AuthState
    data class SignedIn(val uid: String, val email: String) : AuthState
}

class AuthException(message: String) : Exception(message)

/**
 * The app's own email/password account (Firebase Authentication), not a Google account.
 * Library data is synced only for verified accounts; [UserSession] follows the signed-in uid.
 */
@Singleton
class AuthRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val session: UserSession,
) {
    val isAvailable: Boolean = BuildConfig.HAS_FIREBASE_CONFIG && FirebaseApp.getApps(context).isNotEmpty()
    private val auth: FirebaseAuth? = if (isAvailable) FirebaseAuth.getInstance() else null

    private val _state = MutableStateFlow(computeState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    init {
        publish()
        auth?.addAuthStateListener { publish() }
    }

    /** Uid of a signed-in, verified user, or null. */
    val verifiedUid: String? get() = (state.value as? AuthState.SignedIn)?.uid

    private fun computeState(): AuthState {
        val a = auth ?: return AuthState.Unavailable
        val user = a.currentUser ?: return AuthState.SignedOut
        val email = user.email.orEmpty()
        return if (user.isEmailVerified) AuthState.SignedIn(user.uid, email) else AuthState.NeedsVerification(email)
    }

    private fun publish() {
        val s = computeState()
        _state.value = s
        session.setOwner((s as? AuthState.SignedIn)?.uid)
    }

    private fun requireAuth(): FirebaseAuth = auth ?: throw AuthException("Accounts aren't set up in this build.")

    suspend fun signIn(email: String, password: String) = guard {
        requireAuth().signInWithEmailAndPassword(email.trim(), password).await()
        publish()
    }

    /** Creates the account and sends the verification email. */
    suspend fun signUp(email: String, password: String) = guard {
        val result = requireAuth().createUserWithEmailAndPassword(email.trim(), password).await()
        result.user?.sendEmailVerification()?.await()
        publish()
    }

    suspend fun resendVerification() = guard {
        requireAuth().currentUser?.sendEmailVerification()?.await()
    }

    /**
     * Reloads the user after they clicked the link in the email. Also refreshes the ID token
     * so Firestore's security rules see email_verified = true. Returns true when verified.
     */
    suspend fun checkVerified(): Result<Boolean> = guard {
        val user = requireAuth().currentUser ?: throw AuthException("You're signed out.")
        user.reload().await()
        val verified = requireAuth().currentUser?.isEmailVerified == true
        if (verified) requireAuth().currentUser?.getIdToken(true)?.await()
        publish()
        verified
    }

    suspend fun sendPasswordReset(email: String) = guard {
        requireAuth().sendPasswordResetEmail(email.trim()).await()
    }

    fun signOut() {
        auth?.signOut()
        publish()
    }

    private suspend fun <T> guard(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(AuthException(friendlyMessage(e)))
        }

    private fun friendlyMessage(e: Exception): String = when (e) {
        is AuthException -> e.message.orEmpty()
        is FirebaseAuthWeakPasswordException -> "Choose a stronger password (at least 6 characters)."
        is FirebaseAuthUserCollisionException -> "An account with this email already exists. Sign in instead."
        is FirebaseAuthInvalidUserException -> "No account found for this email, or it was disabled."
        is FirebaseAuthInvalidCredentialsException -> "The email or password is incorrect."
        is FirebaseNetworkException -> "No internet connection. Try again when you're online."
        is FirebaseTooManyRequestsException -> "Too many attempts. Wait a little and try again."
        else -> e.localizedMessage ?: "Something went wrong. Please try again."
    }
}
