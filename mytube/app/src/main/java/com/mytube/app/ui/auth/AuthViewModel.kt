package com.mytube.app.ui.auth

import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.auth.AuthRepository
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AuthMode { SIGN_IN, SIGN_UP, RESET }

data class AuthForm(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val confirm: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _form = MutableStateFlow(AuthForm())
    val form: StateFlow<AuthForm> = _form.asStateFlow()
    val authState: StateFlow<AuthState> = auth.state

    fun setMode(mode: AuthMode) = _form.update { it.copy(mode = mode, error = null, info = null, password = "", confirm = "") }
    fun setEmail(value: String) = _form.update { it.copy(email = value.trim(), error = null) }
    fun setPassword(value: String) = _form.update { it.copy(password = value, error = null) }
    fun setConfirm(value: String) = _form.update { it.copy(confirm = value, error = null) }

    fun submit() {
        val f = _form.value
        if (f.busy) return
        val problem = when {
            !Patterns.EMAIL_ADDRESS.matcher(f.email).matches() -> "Enter a valid email address."
            f.mode != AuthMode.RESET && f.password.length < 6 -> "Passwords have at least 6 characters."
            f.mode == AuthMode.SIGN_UP && f.password != f.confirm -> "The passwords don't match."
            else -> null
        }
        if (problem != null) {
            _form.update { it.copy(error = problem) }
            return
        }
        _form.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            val result = when (f.mode) {
                AuthMode.SIGN_IN -> auth.signIn(f.email, f.password)
                AuthMode.SIGN_UP -> auth.signUp(f.email, f.password)
                AuthMode.RESET -> auth.sendPasswordReset(f.email)
            }
            result
                .onSuccess {
                    if (f.mode == AuthMode.RESET) {
                        _form.update {
                            it.copy(busy = false, mode = AuthMode.SIGN_IN, info = "Check ${f.email} for a link to reset your password.")
                        }
                    } else {
                        _form.update { it.copy(busy = false, password = "", confirm = "") }
                    }
                }
                .onFailure { e -> _form.update { it.copy(busy = false, error = e.message) } }
        }
    }

    fun useWithoutAccount() {
        viewModelScope.launch { settings.setUseWithoutAccount(true) }
    }

    // ---------- Email verification ----------

    fun checkVerified() {
        _form.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            auth.checkVerified()
                .onSuccess { verified ->
                    _form.update {
                        it.copy(
                            busy = false,
                            info = if (verified) null else "Not verified yet. Open the link in the email, then try again.",
                        )
                    }
                }
                .onFailure { e -> _form.update { it.copy(busy = false, error = e.message) } }
        }
    }

    fun resendVerification() {
        _form.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            auth.resendVerification()
                .onSuccess { _form.update { it.copy(busy = false, info = "Verification email sent again.") } }
                .onFailure { e -> _form.update { it.copy(busy = false, error = e.message) } }
        }
    }

    fun signOut() {
        auth.signOut()
        _form.value = AuthForm()
    }
}
