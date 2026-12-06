package com.mytube.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Sign in, create an account or reset the password. Shown before the app until the user decides. */
@Composable
fun AuthScreen(viewModel: AuthViewModel = hiltViewModel()) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val password = rememberTextFieldState()
    val confirm = rememberTextFieldState()
    LaunchedEffect(password) { snapshotFlow { password.text.toString() }.collect(viewModel::setPassword) }
    LaunchedEffect(confirm) { snapshotFlow { confirm.text.toString() }.collect(viewModel::setConfirm) }
    LaunchedEffect(form.mode) {
        password.clearText()
        confirm.clearText()
    }

    AuthFrame {
        Text(
            when (form.mode) {
                AuthMode.SIGN_IN -> "Sign in to MyTube"
                AuthMode.SIGN_UP -> "Create your MyTube account"
                AuthMode.RESET -> "Reset your password"
            },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            when (form.mode) {
                AuthMode.RESET -> "We'll email you a link to choose a new password."
                else -> "Your subscriptions, playlists, history, likes and Watch later sync across your devices. " +
                    "This is a MyTube account, not your Google account."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = form.email,
            onValueChange = viewModel::setEmail,
            label = { Text("Email") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = if (form.mode == AuthMode.RESET) ImeAction.Done else ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (form.mode != AuthMode.RESET) {
            PasswordField(
                state = password,
                label = "Password",
                visible = showPassword,
                onToggleVisible = { showPassword = !showPassword },
                imeAction = if (form.mode == AuthMode.SIGN_UP) ImeAction.Next else ImeAction.Done,
                onDone = viewModel::submit,
            )
        }
        if (form.mode == AuthMode.SIGN_UP) {
            PasswordField(
                state = confirm,
                label = "Confirm password",
                visible = showPassword,
                onToggleVisible = { showPassword = !showPassword },
                imeAction = ImeAction.Done,
                onDone = viewModel::submit,
            )
        }
        Messages(form.error, form.info)
        Button(onClick = viewModel::submit, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
            if (form.busy) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            } else {
                Text(
                    when (form.mode) {
                        AuthMode.SIGN_IN -> "Sign in"
                        AuthMode.SIGN_UP -> "Create account"
                        AuthMode.RESET -> "Send reset link"
                    },
                )
            }
        }
        when (form.mode) {
            AuthMode.SIGN_IN -> {
                TextButton(onClick = { viewModel.setMode(AuthMode.RESET) }) { Text("Forgot password?") }
                OutlinedButton(onClick = { viewModel.setMode(AuthMode.SIGN_UP) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Create an account")
                }
            }
            AuthMode.SIGN_UP, AuthMode.RESET ->
                TextButton(onClick = { viewModel.setMode(AuthMode.SIGN_IN) }) { Text("I already have an account") }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = viewModel::useWithoutAccount) { Text("Use without an account") }
        Text(
            "Without an account your library is kept on this phone only. You can sign in later from the Library tab.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Shown after sign-up (or signing in to an unverified account) until the email is confirmed. */
@Composable
fun VerifyEmailScreen(email: String, viewModel: AuthViewModel = hiltViewModel()) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    AuthFrame {
        Icon(Icons.Outlined.MarkEmailUnread, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Verify your email", style = MaterialTheme.typography.headlineSmall)
        Text(
            "We sent a verification link to $email. Open it on any device, then come back and tap the button below. " +
                "Check your spam folder if you don't see it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Messages(form.error, form.info)
        Button(onClick = viewModel::checkVerified, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
            if (form.busy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            else Text("I've verified my email")
        }
        OutlinedButton(onClick = viewModel::resendVerification, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
            Text("Send the email again")
        }
        TextButton(onClick = viewModel::signOut) { Text("Use a different account") }
    }
}

@Composable
private fun PasswordField(
    state: TextFieldState,
    label: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    imeAction: ImeAction,
    onDone: () -> Unit,
) {
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Hide password" else "Show password",
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        onKeyboardAction = { performDefault ->
            if (imeAction == ImeAction.Done) onDone() else performDefault()
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Messages(error: String?, info: String?) {
    if (error != null) {
        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
    if (info != null) {
        Text(info, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AuthFrame(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(color = Color(0xFFE53935), shape = RoundedCornerShape(14.dp), modifier = Modifier.size(width = 64.dp, height = 46.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.padding(6.dp))
                }
                Text("MyTube", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                content()
            }
        }
    }
}
