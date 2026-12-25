package com.nyasar.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyasar.app.BuildConfig
import com.nyasar.app.R
import com.nyasar.app.ui.components.AnimatedScreen
import com.nyasar.app.ui.theme.NyasarContentWidth
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Phase 1 account screens: Login, Register, and the non-skippable
 * ChooseUsername step. All follow the app's shared visual language —
 * AnimatedScreen entrance, NyasarContentWidth.formMaxWidth centered form
 * column (responsive: full width on phones, capped + centered on
 * tablets/landscape), Material3 text fields, and motion tokens.
 */
@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    onGoToRegister: () -> Unit,
    onGoToForgotPassword: () -> Unit = {},
    onGoToEmailOtp: () -> Unit = {},
    onLoginBack: () -> Unit = {},
    viewModel: AuthViewModel = viewModel()
) {
    val form by viewModel.loginForm.collectAsState()
    val session by viewModel.sessionState.collectAsState()

    LaunchedEffect(session) {
        if (session is AuthViewModel.SessionState.SignedIn) onLoginSuccess()
    }

    AuthScaffold(
        title = stringResource(R.string.auth_login_title),
        onBackAction = onLoginBack
    ) {
        var email by rememberSaveable { mutableStateOf("") }
        var password by rememberSaveable { mutableStateOf("") }

        OutlinedTextField(
            value = email,
            onValueChange = { email = it; viewModel.clearFormError() },
            label = { Text(stringResource(R.string.auth_email)) },
            leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            enabled = !form.busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        PasswordField(
            value = password,
            onValueChange = { password = it; viewModel.clearFormError() },
            label = stringResource(R.string.auth_password),
            enabled = !form.busy
        )

        form.errorRes?.let { res ->
            Spacer(Modifier.height(12.dp))
            ErrorBanner(stringResource(res))
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { viewModel.signIn(email, password) },
            enabled = !form.busy && email.isNotBlank() && password.isNotBlank(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        ) {
            if (form.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text(stringResource(R.string.auth_login_cta), fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(8.dp))
        // Forgot password — dedicated screen (2026-09, user request): the
        // email is typed THERE and the "email sent" banner lives there too,
        // so this screen stays purely about signing in.
        TextButton(
            onClick = onGoToForgotPassword,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.auth_forgot_password))
        }

        // Passwordless alternative (2026-11): kode 6 digit ke email. Ditaruh
        // tepat di bawah "lupa kata sandi" karena keduanya menjawab masalah
        // yang sama — orang tidak ingat/mempunyai sandi.
        TextButton(
            onClick = onGoToEmailOtp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.auth_login_with_code))
        }

        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = onGoToRegister,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.auth_no_account_yet))
        }

        // Login Google — offered only when the WEB client id is injected via
        // local.properties (BuildConfig). Credential Manager (Google Play
        // services) returns a Google ID token; gotrue-kt exchanges it for a
        // session via signInWith(IDToken). Outcome surfaces in the same
        // login form state / sessionStatus flow as email sign-in.
        //
        // Loading feedback (2026-09 user report): the ~5s GAP between the
        // tap and the account-chooser sheet happens INSIDE
        // CredentialManager.getCredential() — i.e. BEFORE signInWithGoogle
        // ever flips form.busy, so the old spinner-when-busy never showed
        // during the delay the user actually feels. googleSigningIn covers
        // the whole trip: set on tap, handed over to form.busy once the
        // token reaches the ViewModel, cleared on cancel/failure so the
        // button re-enables for a retry.
        if (BuildConfig.GOOGLE_OAUTH_WEB_CLIENT_ID.isNotBlank()) {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var googleSigningIn by remember { mutableStateOf(false) }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = {
                    googleSigningIn = true
                    scope.launch {
                        try {
                            val option = GetGoogleIdOption.Builder()
                                .setServerClientId(BuildConfig.GOOGLE_OAUTH_WEB_CLIENT_ID)
                                .setFilterByAuthorizedAccounts(false)
                                .build()
                            val request = GetCredentialRequest.Builder()
                                .addCredentialOption(option)
                                .build()
                            val credential = CredentialManager.create(context)
                                .getCredential(context, request).credential
                            // Handover point: from here the ViewModel's
                            // form.busy carries the loading state, so the
                            // tap-phase flag must be released on EVERY path
                            // below (token taken or not) — otherwise a login
                            // failure later would leave a spinner that no
                            // code ever clears.
                            val token = googleIdTokenOf(credential)
                            googleSigningIn = false
                            token?.let(viewModel::signInWithGoogle)
                        } catch (e: GetCredentialException) {
                            // user cancelled / no Google account on device —
                            // silently ignore, standard Credential-Manager UX
                            googleSigningIn = false
                        }
                    }
                },
                enabled = !form.busy && !googleSigningIn,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                if (form.busy || googleSigningIn) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_signing_in))
                } else {
                    Icon(
                        Icons.Outlined.Login,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_google_cta))
                }
            }
        }
    }
}

/**
 * Layar "Lupa kata sandi" terpisah (2026-09, permintaan user): satu kolom
 * email + tombol kirim tautan pemulihan — dipisah dari Login supaya alamat
 * tidak harus diketik dulu di sana, dan banner "email terkirim" tampil di
 * sini. Supabase tidak pernah memberitahu apakah email terdaftar
 * (anti-enumeration), jadi banner sukses selalu tampil untuk request yang
 * valid; tautan membuka halaman reset bilingual di web
 * (app.nyasarnyaman.my.id/auth/reset/) yang bekerja untuk semua versi app.
 */
@Composable
fun ForgotPasswordScreen(
    onBack: () -> Unit = {},
    viewModel: AuthViewModel = viewModel()
) {
    AuthScaffold(
        title = stringResource(R.string.auth_forgot_title),
        onBackAction = onBack
    ) {
        var email by rememberSaveable { mutableStateOf("") }
        val resetState by viewModel.passwordReset.collectAsState()

        Text(
            stringResource(R.string.auth_forgot_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = email,
            // Editing the address clears both the "sent" banner and any
            // error — the next request must reflect the new address.
            onValueChange = { email = it; viewModel.clearPasswordResetSent() },
            label = { Text(stringResource(R.string.auth_email)) },
            leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            enabled = !resetState.busy,
            modifier = Modifier.fillMaxWidth()
        )

        if (resetState.sent) {
            Spacer(Modifier.height(12.dp))
            SuccessBanner(stringResource(R.string.auth_reset_email_sent))
        } else {
            val resetErr = resetState.errorRes
            if (resetErr != null) {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(stringResource(resetErr))
            }
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { viewModel.sendPasswordReset(email) },
            enabled = !resetState.busy && email.isNotBlank(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        ) {
            if (resetState.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text(stringResource(R.string.auth_forgot_cta), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Login tanpa password — kode 6 digit lewat EMAIL (2026-11, permintaan user).
 * Tanpa nomor HP dan tanpa SMS (SMS butuh provider berbayar); memakai kanal
 * email yang sudah dipakai app untuk konfirmasi pendaftaran & reset sandi.
 *
 * Dua langkah dalam satu layar:
 *   1. ketik email → "kirim kode" (Supabase auth/v1/otp, akun dibuat otomatis
 *      bila belum ada — perilaku standar signInWith(OTP));
 *   2. ketik kode → verifikasi. Sukses tidak menavigasi sendiri: sesi muncul
 *      lewat sessionStatus dan NavHost yang memutuskan (gate username sama
 *      seperti login sandi).
 *
 * Server butuh 60 detik sebelum kode baru boleh dikirim untuk user yang
 * sama; tombol "kirim ulang" mengikuti jendela itu supaya tap tidak berujung
 * 429. Kalau email tidak pernah tiba, penyebabnya ada di project (template
 * Magic Link tanpa `{{ .Token }}`, atau SMTP bawaan Supabase yang dibatasi
 * 2 email/jam) — bukan di layar ini.
 */
@Composable
fun EmailOtpScreen(
    onOtpSuccess: () -> Unit,
    onBack: () -> Unit = {},
    onGoToPasswordLogin: () -> Unit = {},
    viewModel: AuthViewModel = viewModel()
) {
    val state by viewModel.otpState.collectAsState()
    val session by viewModel.sessionState.collectAsState()

    LaunchedEffect(session) {
        when (session) {
            is AuthViewModel.SessionState.SignedIn,
            is AuthViewModel.SessionState.NeedsUsername -> onOtpSuccess()
            else -> Unit
        }
    }

    AuthScaffold(
        title = stringResource(R.string.auth_otp_title),
        onBackAction = onBack
    ) {
        var email by rememberSaveable { mutableStateOf("") }
        var code by rememberSaveable { mutableStateOf("") }
        // Cooldown "kirim ulang": countdown presentasi, di-restart setiap
        // kali kode dikirim (resendTick) dan setiap kali langkah 2 muncul.
        var resendLeft by rememberSaveable { mutableStateOf(0) }
        var resendTick by rememberSaveable { mutableStateOf(0) }

        LaunchedEffect(state.codeSent, resendTick) {
            if (!state.codeSent) {
                resendLeft = 0
                return@LaunchedEffect
            }
            resendLeft = 60
            while (resendLeft > 0) {
                delay(1_000)
                resendLeft -= 1
            }
        }

        Text(
            if (state.codeSent) stringResource(R.string.auth_otp_step2_sub, state.email)
            else stringResource(R.string.auth_otp_step1_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))

        if (!state.codeSent) {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it; viewModel.clearOtpError() },
                label = { Text(stringResource(R.string.auth_email)) },
                leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()
            )

            val err = state.errorRes
            if (err != null) {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(stringResource(err))
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { viewModel.sendEmailOtp(email) },
                enabled = !state.busy && email.isNotBlank(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
            modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(stringResource(R.string.auth_otp_send_cta), fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onGoToPasswordLogin,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_otp_use_password))
            }
        } else {
            SuccessBanner(stringResource(R.string.auth_otp_sent_banner))
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = code,
                onValueChange = { input ->
                    code = input.filter { it.isDigit() }.take(6)
                    viewModel.clearOtpError()
                },
                label = { Text(stringResource(R.string.auth_otp_code)) },
                leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()
            )

            val err = state.errorRes
            if (err != null) {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(stringResource(err))
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { viewModel.verifyEmailOtp(code) },
                enabled = !state.busy && code.length == 6,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
            modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(stringResource(R.string.auth_otp_verify_cta), fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = {
                    viewModel.sendEmailOtp(state.email)
                    resendTick += 1
                },
                enabled = !state.busy && resendLeft == 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (resendLeft > 0) stringResource(R.string.auth_otp_resend_in, resendLeft)
                    else stringResource(R.string.auth_otp_resend)
                )
            }
            TextButton(
                onClick = {
                    val sentTo = state.email
                    viewModel.resetOtp()
                    email = sentTo
                    code = ""
                },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_otp_change_email))
            }
        }
    }
}

@Composable
fun RegisterScreen(
    onRegisterSuccess: () -> Unit,
    onBackToLogin: () -> Unit,
    onRegisterBack: () -> Unit = {},
    viewModel: AuthViewModel = viewModel()
) {
    val form by viewModel.registerForm.collectAsState()
    val resend by viewModel.resendState.collectAsState()
    val session by viewModel.sessionState.collectAsState()

    // Two success paths, both gated through the username flow:
    //  - auto-confirm projects create a session immediately → the VM flips
    //    to NeedsUsername → the NavHost shows ChooseUsernameScreen.
    //  - email-confirmation projects stay SignedOut with a confirmation flag
    //    (see below) — user confirms in their inbox first.
    LaunchedEffect(session) {
        when (session) {
            is AuthViewModel.SessionState.NeedsUsername -> onRegisterSuccess()
            else -> Unit
        }
    }

    AuthScaffold(
        title = stringResource(R.string.auth_register_title),
        onBackAction = onRegisterBack
    ) {
        var email by rememberSaveable { mutableStateOf("") }
        var password by rememberSaveable { mutableStateOf("") }
        var confirm by rememberSaveable { mutableStateOf("") }

        val localError = when {
            password.isNotEmpty() && confirm.isNotEmpty() && password != confirm ->
                stringResource(R.string.auth_error_password_mismatch)
            else -> null
        }

        if (form.awaitingEmailConfirmation) {
            // Dedicated "check your email" step (2026-09 user report: the
            // old inline banner was easy to miss — users tapped Create
            // account and sat on a silent form). The form is replaced so
            // the next action is unambiguous: open the inbox, or resend.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Spacer(Modifier.height(12.dp))
                Icon(
                    Icons.Outlined.MarkEmailRead,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.auth_await_email_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.auth_await_email_body, email),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.auth_await_email_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(20.dp))
                if (resend.resent) {
                    SuccessBanner(stringResource(R.string.auth_await_email_resent))
                    Spacer(Modifier.height(12.dp))
                }
                resend.errorRes?.let {
                    ErrorBanner(stringResource(it))
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedButton(
                    onClick = { viewModel.resendConfirmationEmail() },
                    enabled = !resend.busy,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    if (resend.busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(stringResource(R.string.auth_await_email_resend))
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        viewModel.clearResendState()
                        onBackToLogin()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.auth_have_account))
                }
            }
        } else {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it; viewModel.clearFormError() },
                label = { Text(stringResource(R.string.auth_email)) },
                leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                enabled = !form.busy,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            PasswordField(
                value = password,
                onValueChange = { password = it; viewModel.clearFormError() },
                label = stringResource(R.string.auth_password),
                enabled = !form.busy
            )
            Spacer(Modifier.height(12.dp))
            PasswordField(
                value = confirm,
                onValueChange = { confirm = it; viewModel.clearFormError() },
                label = stringResource(R.string.auth_confirm_password),
                enabled = !form.busy
            )

            val errorText = form.errorRes?.let { stringResource(it) } ?: localError
            if (errorText != null) {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(errorText)
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { viewModel.signUp(email, password) },
                enabled = !form.busy && email.isNotBlank() &&
                    password.length >= 6 && password == confirm,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
            modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                if (form.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(stringResource(R.string.auth_register_cta), fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onBackToLogin,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_have_account))
            }
        }
    }
}

/**
 * The non-skippable step after registration. Reached ONLY while the VM sits
 * in SessionState.NeedsUsername; the NavHost makes it the start destination
 * during that state and system back is a no-op here, so there is no path
 * into the app without completing it.
 */
@Composable
fun ChooseUsernameScreen(
    viewModel: AuthViewModel = viewModel()
) {
    val session by viewModel.sessionState.collectAsState()
    val form by viewModel.usernameForm.collectAsState()
    val needsUsername = session as? AuthViewModel.SessionState.NeedsUsername

    AuthScaffold(
        title = stringResource(R.string.username_title),
        showBack = false
    ) {
        var username by rememberSaveable { mutableStateOf("") }
        var checkVersion by remember { mutableStateOf(0) }

        // Debounced availability check while typing.
        LaunchedEffect(username) {
            if (username.trim().length >= 3) {
                val v = ++checkVersion
                delay(400)
                if (v == checkVersion) viewModel.checkUsername(username)
            } else {
                viewModel.checkUsername(username) // resets state for short input
            }
        }

        Text(
            stringResource(R.string.username_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { input ->
                // Enforce charset live (lowercase letters, digits, underscore).
                username = input.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(20)
            },
            label = { Text(stringResource(R.string.username_label)) },
            leadingIcon = { Icon(Icons.Outlined.AlternateEmail, contentDescription = null) },
            supportingText = {
                when {
                    form.checking -> Text(stringResource(R.string.username_checking))
                    form.available == true && username.trim().length >= 3 -> Row {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.widthIn(min = 4.dp))
                        Text(stringResource(R.string.username_available))
                    }
                    form.available == false && username.trim().length >= 3 -> Text(
                        stringResource(form.errorRes ?: R.string.auth_error_username_taken),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            trailingIcon = {
                if (form.checking) CircularProgressIndicator(
                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                )
            },
            singleLine = true,
            enabled = !form.busy,
            isError = form.available == false && username.trim().length >= 3,
            modifier = Modifier.fillMaxWidth()
        )

        form.errorRes?.let { res ->
            if (form.available == null || form.available == false) {
                Spacer(Modifier.height(8.dp))
                if (form.available == null) ErrorBanner(stringResource(res))
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { needsUsername?.let { viewModel.confirmUsername(it.userId, username) } },
            enabled = !form.busy && form.available == true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.pill),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        ) {
            if (form.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text(stringResource(R.string.username_confirm_cta), fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.username_rules),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// --- shared building blocks -------------------------------------------------

/** Centered, width-capped scaffold used by all three auth screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthScaffold(
    title: String,
    showBack: Boolean = true,
    onBackAction: () -> Unit = {},
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Scaffold(
        containerColor = com.nyasar.app.ui.theme.LocalFeedCanvas.current,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = com.nyasar.app.ui.theme.LocalFeedCanvas.current
                ),
                title = { Text(title) },
                navigationIcon = {
                    if (showBack) {
                        // A real back arrow would offer escaping the flow —
                        // auth screens are entered intentionally, so the
                        // system back gesture remains the only exit.
                        IconButton(onClick = onBackAction) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedScreen {
                Column(
                    modifier = Modifier
                        .imePadding()
                        .widthIn(max = NyasarContentWidth.formMaxWidth)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Outlined.Hiking,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(vertical = 20.dp)
                            .size(56.dp)
                    )
                    content()
                }
            }
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(
                        if (visible) R.string.auth_hide_password else R.string.auth_show_password
                    )
                )
            }
        },
        visualTransformation = if (visible) VisualTransformation.None
        else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ErrorBanner(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.widthIn(min = 6.dp))
        Text(
            text,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun SuccessBanner(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.MarkEmailRead,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.widthIn(min = 6.dp))
        Text(
            text,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/**
 * Extracts the Google ID token from a Credential Manager result, or null
 * when the credential is not a Google ID token (defensive — the request was
 * built with GetGoogleIdOption, but third-party credential providers can
 * technically answer a federated request too).
 */
fun googleIdTokenOf(credential: androidx.credentials.Credential): String? =
    if (credential is CustomCredential &&
        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
        GoogleIdTokenCredential.createFrom(credential.data).idToken
    } else null
