package app.notes.secret.cwp.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notes.secret.cwp.R
import app.notes.secret.cwp.auth.AuthViewModel
import app.notes.secret.cwp.auth.UsernameStatus
import app.notes.secret.cwp.auth.Validation
import app.notes.secret.cwp.ui.BrandAmber
import app.notes.secret.cwp.ui.BrandBlue
import app.notes.secret.cwp.ui.DangerRed
import app.notes.secret.cwp.ui.SuccessGreen
import app.notes.secret.cwp.ui.AppDialog
import app.notes.secret.cwp.ui.glass.GlassButton
import app.notes.secret.cwp.ui.glass.GlassButtonStyle
import app.notes.secret.cwp.ui.glass.GlassCard
import app.notes.secret.cwp.ui.glass.GlassTextField
import kotlinx.coroutines.delay

private enum class AuthPage { Welcome, Login, Signup }

/** Everything shown before sign-in: welcome, login and signup, with slide transitions. */
@Composable
fun AuthFlow(vm: AuthViewModel, firebaseConfigured: Boolean) {
    var page by rememberSaveable { mutableStateOf(AuthPage.Welcome.name) }
    val current = AuthPage.valueOf(page)
    val notice by vm.notice.collectAsState()

    BackHandler(enabled = current != AuthPage.Welcome) { page = AuthPage.Welcome.name; vm.clearMessages() }

    Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                if (targetState.ordinal > initialState.ordinal) {
                    (slideInHorizontally(tween(300)) { it / 4 } + fadeIn(tween(300))) togetherWith (slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(200)))
                } else {
                    (slideInHorizontally(tween(300)) { -it / 4 } + fadeIn(tween(300))) togetherWith (slideOutHorizontally(tween(300)) { it / 4 } + fadeOut(tween(200)))
                }
            },
            label = "authPage",
        ) { p ->
            when (p) {
                AuthPage.Welcome -> WelcomeScreen(
                    notice = notice ?: if (!firebaseConfigured) "Firebase is not configured yet: add app/google-services.json and rebuild." else null,
                    onLogin = { vm.clearNotice(); page = AuthPage.Login.name },
                    onSignup = { vm.clearNotice(); page = AuthPage.Signup.name },
                )
                AuthPage.Login -> LoginScreen(vm, onBack = { page = AuthPage.Welcome.name; vm.clearMessages() }, onSignup = { vm.clearMessages(); page = AuthPage.Signup.name })
                AuthPage.Signup -> SignupScreen(vm, onBack = { page = AuthPage.Welcome.name; vm.clearMessages() }, onLogin = { vm.clearMessages(); page = AuthPage.Login.name })
            }
        }
    }
}

// ---- welcome ----------------------------------------------------------------------------------------------------

@Composable
private fun WelcomeScreen(notice: String?, onLogin: () -> Unit, onSignup: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    Box(modifier = Modifier.fillMaxSize()) {
        // Soft blue and amber glows behind the glass card.
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(listOf(BrandBlue.copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width * 0.95f, size.height * 0.08f), radius = size.width * 0.75f),
                radius = size.width * 0.75f, center = Offset(size.width * 0.95f, size.height * 0.08f),
            )
            drawCircle(
                brush = Brush.radialGradient(listOf(BrandAmber.copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width * 0.05f, size.height * 0.92f), radius = size.width * 0.7f),
                radius = size.width * 0.7f, center = Offset(size.width * 0.05f, size.height * 0.92f),
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedVisibility(visible = visible, enter = fadeIn(tween(700)) + slideInVertically(tween(700)) { it / 5 }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(id = R.drawable.logo),
                        contentDescription = "Notes App logo",
                        modifier = Modifier.size(128.dp).clip(RoundedCornerShape(32.dp)),
                    )
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF0B1235))) { append("Notes ") }
                            withStyle(SpanStyle(color = BrandBlue)) { append("App") }
                        },
                        fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 20.dp),
                    )
                    Text("Capture \u2022 Organize \u2022 Sync \u2022 Secure", fontSize = 15.sp, color = Color(0xFF5A6482), modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(Modifier.height(28.dp))
            AnimatedVisibility(visible = visible, enter = fadeIn(tween(900, delayMillis = 200)) + slideInVertically(tween(900, delayMillis = 200)) { it / 4 }) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Welcome", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B1235))
                        Text(
                            "Write notes, keep them organised and protect your private space with your fingerprint and a six-digit passcode.",
                            fontSize = 14.sp, lineHeight = 21.sp, color = Color(0xFF5A6482),
                        )
                        if (notice != null) {
                            Text(notice, fontSize = 13.sp, color = DangerRed)
                        }
                        Spacer(Modifier.height(4.dp))
                        GlassButton("Login", onLogin, Modifier.fillMaxWidth())
                        GlassButton("Create Account", onSignup, Modifier.fillMaxWidth(), style = GlassButtonStyle.Soft)
                    }
                }
            }
        }
    }
}

// ---- shared bits ------------------------------------------------------------------------------------------------

@Composable
private fun AuthHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Column {
        IconButton(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color(0xFF0B1235))
        }
        Text(title, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B1235), modifier = Modifier.padding(start = 12.dp, top = 8.dp))
        Text(subtitle, fontSize = 15.sp, color = Color(0xFF5A6482), modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 12.dp))
    }
}

@Composable
private fun PasswordToggle(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = if (visible) "Hide password" else "Show password",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Banner(error: String?, info: String?) {
    if (error != null) {
        Text(error, color = DangerRed, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DangerRed.copy(alpha = 0.1f)).padding(12.dp))
    } else if (info != null) {
        Text(info, color = SuccessGreen, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SuccessGreen.copy(alpha = 0.12f)).padding(12.dp))
    }
}

@Composable
private fun CheckRow(checked: Boolean, onToggle: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(24.dp).clip(RoundedCornerShape(7.dp))
                .background(if (checked) BrandBlue else Color.Transparent)
                .border(1.5.dp, if (checked) BrandBlue else Color(0xFFB8C2DA), RoundedCornerShape(7.dp))
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) { if (checked) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.width(10.dp))
        content()
    }
}

// ---- login ------------------------------------------------------------------------------------------------------

@Composable
private fun LoginScreen(vm: AuthViewModel, onBack: () -> Unit, onSignup: () -> Unit) {
    val ui by vm.ui.collectAsState()
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }
    var remember by rememberSaveable { mutableStateOf(vm.rememberSession) }
    var forgot by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    val emailError = Validation.email(email)
    val passError = if (password.isEmpty()) "Enter your password" else null

    fun submit() {
        submitted = true
        if (emailError == null && passError == null) vm.login(email, password, remember)
    }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        AuthHeader("Welcome back", "Log in to your notes", onBack)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GlassTextField(
                    value = email, onValueChange = { email = it }, label = "Email", placeholder = "you@example.com",
                    leadingIcon = Icons.Outlined.Email, keyboardType = KeyboardType.Email,
                    onImeAction = { focus.moveFocus(FocusDirection.Down) },
                    error = if (submitted) emailError else null,
                )
                GlassTextField(
                    value = password, onValueChange = { password = it }, label = "Password", placeholder = "Your password",
                    leadingIcon = Icons.Outlined.Lock, password = true, passwordVisible = show,
                    trailing = { PasswordToggle(show) { show = !show } },
                    imeAction = ImeAction.Done, onImeAction = { focus.clearFocus(); submit() },
                    error = if (submitted) passError else null,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    CheckRow(remember, { remember = !remember }) { Text("Remember session", fontSize = 14.sp, color = Color(0xFF0B1235)) }
                    Spacer(Modifier.weight(1f))
                    Text("Forgot password?", color = BrandBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { forgot = true })
                }
                Banner(ui.error, ui.info)
                GlassButton("Login", onClick = { focus.clearFocus(); submit() }, modifier = Modifier.fillMaxWidth(), loading = ui.loading)
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text("New here? ", color = Color(0xFF5A6482), fontSize = 14.sp)
            Text("Create account", color = BrandBlue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onSignup))
        }
    }

    if (forgot) {
        ForgotPasswordDialog(vm, initialEmail = email.trim(), onDismiss = { forgot = false; vm.clearMessages() })
    }
}

@Composable
private fun ForgotPasswordDialog(vm: AuthViewModel, initialEmail: String, onDismiss: () -> Unit) {
    val ui by vm.ui.collectAsState()
    var email by remember { mutableStateOf(initialEmail) }
    var submitted by remember { mutableStateOf(false) }
    val error = Validation.email(email)
    AppDialog(onDismiss) {
        Text("Reset password", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
        Text("We'll email you a link to choose a new password.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
        GlassTextField(
            value = email, onValueChange = { email = it }, label = "Email", placeholder = "you@example.com",
            leadingIcon = Icons.Outlined.Email, keyboardType = KeyboardType.Email, imeAction = ImeAction.Done,
            error = if (submitted) error else null,
        )
        Box(modifier = Modifier.padding(top = 12.dp)) { Banner(ui.error, ui.info) }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.width(8.dp))
            GlassButton("Send link", onClick = { submitted = true; if (error == null) vm.resetPassword(email) }, loading = ui.loading, modifier = Modifier.width(140.dp))
        }
    }
}

// ---- signup -----------------------------------------------------------------------------------------------------

@Composable
private fun SignupScreen(vm: AuthViewModel, onBack: () -> Unit, onLogin: () -> Unit) {
    val ui by vm.ui.collectAsState()
    var name by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }
    var accepted by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var legal by remember { mutableStateOf<String?>(null) }
    var availability by remember { mutableStateOf(UsernameStatus.Idle) }
    val focus = LocalFocusManager.current

    val nameError = Validation.fullName(name)
    val userError = Validation.username(username)
    val emailError = Validation.email(email)
    val passError = Validation.password(password)
    val confirmError = Validation.confirm(password, confirm)

    // Live "is this username free?" check, a short moment after the user stops typing.
    LaunchedEffect(username) {
        if (userError != null) { availability = UsernameStatus.Idle; return@LaunchedEffect }
        availability = UsernameStatus.Checking
        delay(500)
        availability = vm.usernameStatus(username)
    }
    val usernameProblem = when {
        username.isNotEmpty() && userError != null -> userError
        availability == UsernameStatus.Taken -> "That username is taken"
        else -> null
    }

    fun submit() {
        submitted = true
        val ok = nameError == null && userError == null && emailError == null && passError == null &&
            confirmError == null && accepted && availability != UsernameStatus.Taken
        if (ok) vm.signUp(name, username, email, password)
    }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        AuthHeader("Create account", "It only takes a minute", onBack)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GlassTextField(
                    value = name, onValueChange = { name = it }, label = "Full name", placeholder = "Your name", leadingIcon = Icons.Outlined.Person,
                    onImeAction = { focus.moveFocus(FocusDirection.Down) }, error = if (submitted || name.isNotEmpty()) nameError else null, maxLength = 60,
                )
                GlassTextField(
                    value = username, onValueChange = { username = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' || c == '.' } },
                    label = "Username", placeholder = "e.g. rahul.sharma", leadingIcon = Icons.Outlined.AlternateEmail,
                    onImeAction = { focus.moveFocus(FocusDirection.Down) }, maxLength = 20,
                    error = if (submitted || username.isNotEmpty()) usernameProblem else null,
                    trailing = {
                        when (availability) {
                            UsernameStatus.Checking -> Text("checking\u2026", fontSize = 12.sp, color = Color(0xFF5A6482))
                            UsernameStatus.Available -> if (userError == null) Icon(Icons.Filled.Check, contentDescription = "Available", tint = SuccessGreen)
                            else -> {}
                        }
                    },
                )
                GlassTextField(
                    value = email, onValueChange = { email = it }, label = "Email", placeholder = "you@example.com", leadingIcon = Icons.Outlined.Email,
                    keyboardType = KeyboardType.Email, onImeAction = { focus.moveFocus(FocusDirection.Down) },
                    error = if (submitted || email.isNotEmpty()) emailError else null,
                )
                GlassTextField(
                    value = password, onValueChange = { password = it }, label = "Password", placeholder = "At least 8 characters",
                    leadingIcon = Icons.Outlined.Lock, password = true, passwordVisible = show,
                    trailing = { PasswordToggle(show) { show = !show } },
                    onImeAction = { focus.moveFocus(FocusDirection.Down) }, error = if (submitted || password.isNotEmpty()) passError else null,
                )
                GlassTextField(
                    value = confirm, onValueChange = { confirm = it }, label = "Confirm password", placeholder = "Repeat your password",
                    leadingIcon = Icons.Outlined.Lock, password = true, passwordVisible = show,
                    imeAction = ImeAction.Done, onImeAction = { focus.clearFocus() },
                    error = if (submitted || confirm.isNotEmpty()) confirmError else null,
                )
                Column {
                    CheckRow(accepted, { accepted = !accepted }) {
                        Text(
                            text = buildAnnotatedString {
                                append("I agree to the ")
                                withStyle(SpanStyle(color = BrandBlue, fontWeight = FontWeight.SemiBold)) { append("Terms") }
                                append(" and ")
                                withStyle(SpanStyle(color = BrandBlue, fontWeight = FontWeight.SemiBold)) { append("Privacy Policy") }
                            },
                            fontSize = 14.sp, color = Color(0xFF0B1235),
                            modifier = Modifier.clickable { legal = "terms" },
                        )
                    }
                    if (submitted && !accepted) Text("Please accept the terms to continue", color = DangerRed, fontSize = 12.sp, modifier = Modifier.padding(start = 34.dp, top = 4.dp))
                }
                Banner(ui.error, ui.info)
                GlassButton("Create Account", onClick = { focus.clearFocus(); submit() }, modifier = Modifier.fillMaxWidth(), loading = ui.loading)
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text("Already have an account? ", color = Color(0xFF5A6482), fontSize = 14.sp)
            Text("Login", color = BrandBlue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onLogin))
        }
    }

    if (legal != null) LegalDialog(onDismiss = { legal = null })
}

@Composable
private fun LegalDialog(onDismiss: () -> Unit) {
    AppDialog(onDismiss) {
        Text("Terms & Privacy", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
        Column(modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LegalPoint("Your account", "We store your name, username and email with Firebase so you can sign in. Your password is handled by Firebase Authentication and is never visible to us.")
            LegalPoint("Your notes", "Notes and attachments are saved on this device. They are only uploaded if you connect Google Drive backup.")
            LegalPoint("Private Space", "The Private Space passcode is stored only on this phone, protected by the Android Keystore. It is never sent to a server.")
            LegalPoint("Messages", "Chat messages are stored in Firebase and protected by access rules, so only the people in a conversation can read it. They are not end-to-end encrypted yet.")
            LegalPoint("Your choices", "You can log out at any time. Be respectful: don't use the app for harassment or anything illegal.")
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
            GlassButton("Got it", onClick = onDismiss, modifier = Modifier.width(120.dp))
        }
    }
}

@Composable
private fun LegalPoint(title: String, body: String) {
    Column {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(body, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Start)
    }
}
