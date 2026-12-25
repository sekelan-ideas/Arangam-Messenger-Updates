package com.arangam.messenger.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arangam.messenger.ui.theme.SangamTeal
import com.arangam.messenger.vm.AuthViewModel

/** Splash shown while restoring the session. */
@Composable
fun SplashScreen() {
    val pulse = rememberInfiniteTransition(label = "logo")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logoScale"
    )
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SangamMark(140, Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        })
        Spacer(Modifier.height(16.dp))
        Text(
            "Arangam",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Where friends & family meet",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Shown when the app was built without backend credentials. */
@Composable
fun SetupScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SangamMark(120)
        Spacer(Modifier.height(16.dp))
        Text(
            "Arangam",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "This build is not connected to a chat service yet. " +
                "The next build, with the backend switched on, will let you sign in and chat.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun AuthScreen(onDone: () -> Unit) {
    val vm: AuthViewModel = viewModel()
    var mode by remember { mutableStateOf("login") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var forgotOpen by remember { mutableStateOf(false) }
    var forgotId by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var codeMode by remember { mutableStateOf("") }
    var newPw by remember { mutableStateOf("") }
    var newPw2 by remember { mutableStateOf("") }
    var scanLoginOpen by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(14.dp)

    AuroraBackground(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            SangamMark(92)
            Spacer(Modifier.height(10.dp))
            Text(
                "Arangam",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Where friends & family meet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(22.dp))

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (vm.needsConfirm || codeMode.isNotEmpty()) {
                        // Email verification / password reset / new password flow
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = SangamTeal.copy(alpha = 0.14f),
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (codeMode == "newpass") Icons.Rounded.Key
                                    else Icons.Rounded.MarkEmailRead,
                                    contentDescription = null,
                                    tint = SangamTeal,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (codeMode == "newpass") "Set a new password" else "Check your email",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        if (vm.confirmEmail.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                vm.confirmEmail,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        }
                        if (codeMode != "newpass") {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (codeMode == "reset")
                                    "Open that email and tap the link inside to reset your password."
                                else
                                    "Open that email and tap the confirmation link to activate your account.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(Modifier.height(16.dp))

                        if (codeMode == "newpass") {
                            OutlinedTextField(
                                value = newPw,
                                onValueChange = { newPw = it },
                                label = { Text("New password") },
                                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            if (showPassword) Icons.Filled.Visibility
                                            else Icons.Filled.VisibilityOff,
                                            contentDescription = if (showPassword) "Hide password" else "Show password"
                                        )
                                    }
                                },
                                shape = fieldShape,
                                singleLine = true,
                                visualTransformation = if (showPassword) VisualTransformation.None
                                else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = newPw2,
                                onValueChange = { newPw2 = it },
                                label = { Text("Confirm new password") },
                                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                shape = fieldShape,
                                singleLine = true,
                                isError = newPw2.isNotEmpty() && newPw != newPw2,
                                supportingText = {
                                    if (newPw2.isNotEmpty()) {
                                        Text(
                                            if (newPw == newPw2) "Passwords match"
                                            else "Passwords do not match"
                                        )
                                    }
                                },
                                visualTransformation = if (showPassword) VisualTransformation.None
                                else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { vm.setNewPassword(newPw) { codeMode = "" } },
                                enabled = !vm.busy && newPw.length >= 6 && newPw == newPw2,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                Text("Save password", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            OutlinedTextField(
                                value = code,
                                onValueChange = { t -> code = t.filter { it.isDigit() }.take(8) },
                                label = { Text("Verification code (optional)") },
                                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                                supportingText = { Text("If your email shows a code, enter it here instead of tapping the link.") },
                                shape = fieldShape,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    val isReset = codeMode == "reset"
                                    vm.verifyCode(code, isReset) {
                                        if (isReset) codeMode = "newpass" else onDone()
                                    }
                                },
                                enabled = !vm.busy && code.length >= 6,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                if (vm.busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Confirm", fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(onClick = { vm.resendCode(codeMode == "reset") }) {
                                    Text("Resend email")
                                }
                                TextButton(onClick = {
                                    codeMode = ""
                                    vm.cancelConfirm()
                                    vm.clearMessages()
                                }) {
                                    Text("Back")
                                }
                            }
                        }

                        vm.notice?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                it,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                        vm.error?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                it,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        // Clean segmented switcher: Log in | Create account
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("login" to "Log in", "signup" to "Create account").forEach { (id, label) ->
                                val selected = mode == id
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (selected) SangamTeal else Color.Transparent)
                                        .clickable {
                                            if (mode != id) {
                                                mode = id
                                                vm.clearMessages()
                                            }
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) Color(0xFF06131E)
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))

                        if (mode == "signup") {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text("Your name") },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                shape = fieldShape,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = username,
                                onValueChange = {
                                    username = it.lowercase()
                                        .filter { ch -> ch in 'a'..'z' || ch in '0'..'9' || ch == '_' }
                                    vm.checkUsername(username)
                                },
                                label = { Text("Username (a-z, 0-9, _)") },
                                leadingIcon = { Icon(Icons.Rounded.AlternateEmail, contentDescription = null) },
                                shape = fieldShape,
                                singleLine = true,
                                isError = vm.usernameCheck == "taken",
                                supportingText = {
                                    when (vm.usernameCheck) {
                                        "checking" -> Text("Checking @$username…")
                                        "free" -> Text("@$username is available")
                                        "taken" -> Text("@$username is already taken")
                                        else -> Text("Friends find you with this")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                        }

                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(if (mode == "signup") "Email address" else "Email or username") },
                            leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                            shape = fieldShape,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                            shape = fieldShape,
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None
                            else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        if (showPassword) Icons.Filled.Visibility
                                        else Icons.Filled.VisibilityOff,
                                        contentDescription =
                                            if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (mode == "signup") {
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = confirm,
                                onValueChange = { confirm = it },
                                label = { Text("Confirm password") },
                                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                shape = fieldShape,
                                singleLine = true,
                                isError = confirm.isNotEmpty() && confirm != password,
                                supportingText = {
                                    if (confirm.isNotEmpty()) {
                                        Text(
                                            if (confirm == password) "Passwords match"
                                            else "Passwords do not match"
                                        )
                                    }
                                },
                                visualTransformation = if (showPassword) VisualTransformation.None
                                else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = {
                                    vm.clearMessages()
                                    forgotId = email
                                    forgotOpen = true
                                }) {
                                    Text("Forgot password?")
                                }
                            }
                        }

                        vm.notice?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                it,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                        vm.error?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                it,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = {
                                if (mode == "signup") {
                                    vm.signUp(email, password, username, displayName, onDone)
                                } else {
                                    vm.signIn(email, password, onDone)
                                }
                            },
                            enabled = !vm.busy &&
                                email.isNotBlank() &&
                                password.length >= 6 &&
                                (mode == "login" ||
                                    (email.contains('@') &&
                                        username.length in 3..20 && displayName.isNotBlank() &&
                                        confirm == password && vm.usernameCheck != "taken")),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SangamTeal,
                                contentColor = Color(0xFF06131E)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            if (vm.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Color(0xFF06131E),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    if (mode == "signup") "Create my account" else "Log in",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (mode == "login") {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        vm.clearMessages()
                                        scanLoginOpen = true
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.QrCodeScanner,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Link this phone via QR code",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            EncryptionNote()
            Spacer(Modifier.height(24.dp))
        }
    }

    if (scanLoginOpen) {
        QrScannerScreen(
            title = "Scan Link QR from your signed-in phone",
            onScanned = { raw ->
                scanLoginOpen = false
                val uMatch = Regex("[?&]u=([^&\\s]+)").find(raw)
                val pMatch = Regex("[?&]p=([^&\\s]+)").find(raw)
                val addMatch = Regex("(?:arangam|sangam)://add\\?u=([A-Za-z0-9_]+)").find(raw)
                val scannedUser = uMatch?.groupValues?.get(1) ?: addMatch?.groupValues?.get(1)
                val scannedPw = pMatch?.groupValues?.get(1)?.let { b64 ->
                    runCatching {
                        String(
                            android.util.Base64.decode(
                                b64,
                                android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE
                            ),
                            Charsets.UTF_8
                        )
                    }.getOrNull()
                }
                if (!scannedUser.isNullOrBlank() && !scannedPw.isNullOrBlank()) {
                    email = scannedUser
                    password = scannedPw
                    vm.signIn(scannedUser, scannedPw, onDone)
                } else if (!scannedUser.isNullOrBlank()) {
                    email = scannedUser
                }
            },
            onClose = { scanLoginOpen = false }
        )
    }

    if (forgotOpen) {
        AlertDialog(
            onDismissRequest = { forgotOpen = false },
            containerColor = glassSurfaceColor(0.96f),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Key,
                        contentDescription = null,
                        tint = SangamTeal,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Reset password", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column {
                    Text(
                        "Enter your email address or username and we'll send you a reset link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = forgotId,
                        onValueChange = { forgotId = it },
                        label = { Text("Email or username") },
                        leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (forgotId.isNotBlank()) {
                            vm.resetPassword(forgotId)
                            forgotOpen = false
                            codeMode = "reset"
                        }
                    },
                    enabled = forgotId.isNotBlank(),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Send reset link") }
            },
            dismissButton = {
                TextButton(onClick = { forgotOpen = false }) { Text("Cancel") }
            }
        )
    }
}
