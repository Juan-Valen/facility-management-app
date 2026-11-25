package fi.metropolia.facilitymanagement

import com.microsoft.identity.nativeauth.statemachine.states.AccountState
import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.Session
import fi.metropolia.facilitymanagement.data.remote.UserDto
import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.nativeauth.*
import com.microsoft.identity.nativeauth.parameters.*
import com.microsoft.identity.nativeauth.statemachine.results.*
import com.microsoft.identity.nativeauth.statemachine.errors.ResetPasswordSubmitPasswordError
import kotlinx.coroutines.*

private enum class Page(val heading: String) {
    Welcome("Welcome"), Login("Sign In"), Signup("Create Account"), Profile("Set Up Profile"),
    Method("Verification Method"), Contact("Verification Email"), Reset("Reset Password"), Code("Verification Code"), NewPassword("Set New Password")
}

@Composable
internal fun LoginFlow(content: @Composable (() -> Unit) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var client by remember { mutableStateOf<INativeAuthPublicClientApplication?>(null) }
    var page by remember { mutableStateOf(Page.Welcome) }
    var origin by remember { mutableStateOf(Page.Login) }
    var authenticated by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val profile = remember { mutableStateListOf("", "", "", "") }
    // Each MSAL challenge carries its own continuation. Submit the code to the state that issued it.
    var challenge by remember { mutableStateOf<(suspend (String) -> Any)?>(null) }
    var methods by remember { mutableStateOf(emptyList<AuthMethod>()) }
    var selectMethod by remember { mutableStateOf<(suspend (AuthMethod) -> Any)?>(null) }
    var verificationEmail by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    var initAttempt by remember { mutableIntStateOf(0) }
    var initFailed by remember { mutableStateOf(false) }
    fun openSession(state: AccountState) {
        val identity = state.getAccount()
        Session.authenticate(UserDto(identity.id, identity.username.orEmpty(), "")) {
            val scope = ApiConfig.apiScope
            check(scope.isNotBlank()) { "Configure the delegated WeClean API scope" }
            val token = state.getAccessToken(NativeAuthGetAccessTokenParameters().apply { scopes = listOf(scope) })
            check(token is GetAccessTokenResult.Complete) { "Unable to acquire a WeClean API token" }
            token.resultValue.accessToken
        }
        authenticated = true
    }

    LaunchedEffect(initAttempt) {
        initFailed = false
        try {
            val auth = withContext(Dispatchers.IO) {
                PublicClientApplication.createNativeAuthPublicClientApplication(context, R.raw.auth_config)
            }
            // Restore a session only after MSAL returns a usable token for the cached account.
            when (val cached = auth.getCurrentAccount()) {
                is GetAccountResult.AccountFound -> {
                    if (cached.resultValue.getAccessToken(NativeAuthGetAccessTokenParameters()) is GetAccessTokenResult.Complete) openSession(cached.resultValue)
                    else initFailed = true
                }
                GetAccountResult.NoAccountFound -> Unit
                else -> initFailed = true
            }
            if (!initFailed) client = auth
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            initFailed = true
            android.util.Log.w("WeCleanAuth", "Initialization failed: " + e.javaClass.simpleName)
        }
    }

    fun navigate(next: Page) {
        page = next
        error = ""
    }
    fun back() {
        if (busy) return
        val next = when (page) {
            Page.Profile -> Page.Signup
            Page.Reset -> Page.Login
            Page.Code, Page.NewPassword, Page.Method, Page.Contact -> if (origin == Page.Profile) Page.Signup else origin
            else -> Page.Welcome
        }
        challenge = null
        code = ""
        password = ""
        navigate(next)
    }
    suspend fun handle(result: Any) {
        when (result) {
            is SignInResult.Complete -> {
                password = ""
                code = ""
                challenge = null
                error = ""
                openSession(result.resultValue)
            }
            is SignInResult.CodeRequired -> {
                challenge = { result.nextState.submitCode(it) }
                code = ""
                navigate(Page.Code)
            }
            is SignInResult.PasswordRequired -> handle(result.nextState.submitPassword(password.toCharArray()))
            is MFARequiredResult.SelectionRequired -> {
                methods = result.authMethods
                selectMethod = { result.nextState.requestChallenge(it) }
                navigate(Page.Method)
            }
            is SignInResult.StrongAuthMethodRegistrationRequired -> {
                methods = result.authMethods.filter { it.challengeChannel.equals("email", true) }
                selectMethod = { method ->
                    result.nextState.challengeAuthMethod(NativeAuthChallengeAuthMethodParameters(method).also {
                        it.verificationContact = verificationEmail.trim()
                    })
                }
                verificationEmail = ""
                navigate(Page.Contact)
                if (methods.isEmpty()) error = "Email verification is unavailable for this account."
            }
            is RegisterStrongAuthChallengeResult.VerificationRequired -> {
                challenge = { result.result.getNextState().submitChallenge(it) }
                code = ""
                navigate(Page.Code)
            }
            is SignInResult.MFARequired -> handle(result.nextState.requestChallenge())
            is MFARequiredResult.VerificationRequired -> {
                challenge = { result.nextState.submitChallenge(it) }
                code = ""
                navigate(Page.Code)
            }
            is SignUpResult.AttributesRequired -> {
                val attributes = UserAttributes.Builder()
                // Preserve tenant-specific attribute names when mapping them to the profile form.
                for (attribute in result.requiredAttributes) {
                    val key = attribute.attributeName ?: continue
                    val value = when (key.substringAfterLast('_').lowercase()) {
                        "givenname", "firstname" -> profile[0]
                        "surname", "lastname" -> profile[1]
                        "mobilephone", "phonenumber" -> profile[2]
                        "displayname", "nickname" -> profile[3]
                        else -> { error = "Your organization also requires the profile field: $key."; return }
                    }
                    attributes.customAttribute(key, value.trim())
                }
                val updated = result.nextState.submitAttributes(attributes.build())
                if (updated is SignUpResult.AttributesRequired) error = "Check the profile information requested by your organization."
                else handle(updated)
            }
            is SignUpResult.CodeRequired -> {
                challenge = { result.nextState.submitCode(it) }
                code = ""
                navigate(Page.Code)
            }
            is SignUpResult.PasswordRequired -> handle(result.nextState.submitPassword(password.toCharArray()))
            is SignUpResult.Complete -> handle(result.nextState.signIn(NativeAuthSignInContinuationParameters().apply {
                if (ApiConfig.apiScope.isNotBlank()) scopes = listOf(ApiConfig.apiScope)
            }))
            is ResetPasswordStartResult.CodeRequired -> {
                challenge = { result.nextState.submitCode(it) }
                code = ""
                navigate(Page.Code)
            }
            is ResetPasswordSubmitCodeResult.PasswordRequired -> {
                challenge = { result.nextState.submitPassword(it.toCharArray()) }
                password = ""
                navigate(Page.NewPassword)
            }
            is ResetPasswordSubmitPasswordError -> {
                error = when {
                    result.isInvalidPassword() -> "This password was rejected. Try a longer, unique password with a mix of letters, numbers and symbols."
                    result.isPasswordResetFailed() -> "The service could not complete the reset. Go back and request a new code."
                    else -> "Unable to save the password. Check your connection or start a new reset."
                }
            }
            is ResetPasswordResult.Complete -> {
                password = ""
                challenge = null
                code = ""
                navigate(Page.Login)
                error = "Password updated. Sign in with your new password."
            }
            else -> error = "This step could not be completed. Check your details or contact your team administrator."
        }
    }
    fun submit(method: AuthMethod? = null) {
        if (busy) return
        if (page == Page.Signup) { navigate(Page.Profile); return }
        busy = true
        error = ""
        scope.launch {
            try {
                val auth = client ?: return@launch
                if (page in listOf(Page.Login, Page.Reset, Page.Profile)) origin = page
                val result = when (page) {
                    Page.Login -> auth.signIn(NativeAuthSignInParameters(email.trim()).also {
                        it.password = password.toCharArray()
                        if (ApiConfig.apiScope.isNotBlank()) it.scopes = listOf(ApiConfig.apiScope)
                    })
                    Page.Profile -> auth.signUp(NativeAuthSignUpParameters(email.trim()).also {
                        it.password = password.toCharArray()
                        it.attributes = UserAttributes.Builder().givenName(profile[0].trim()).surname(profile[1].trim())
                            .displayName(profile[3].trim()).build()
                    })
                    Page.Reset -> auth.resetPassword(NativeAuthResetPasswordParameters(email.trim()))
                    Page.Method, Page.Contact -> (method ?: methods.firstOrNull())?.let { selectMethod?.invoke(it) }
                    Page.Code -> challenge?.invoke(code.trim())
                    Page.NewPassword -> challenge?.invoke(password)
                    else -> null
                }
                if (result != null) handle(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = "Unable to reach the sign-in service. Please try again." }
            finally { busy = false }
        }
    }
    if (authenticated) {
        content {
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        val account = client?.getCurrentAccount()
                        if (account == GetAccountResult.NoAccountFound ||
                            (account is GetAccountResult.AccountFound && account.resultValue.signOut() == SignOutResult.Complete)) {
                            challenge = null
                            selectMethod = null
                            methods = emptyList()
                            verificationEmail = ""
                            profile.indices.forEach { profile[it] = "" }
                            email = ""
                            password = ""
                            code = ""
                            navigate(Page.Login)
                            Session.clear()
                            authenticated = false
                        } else error = "Sign out failed. Please try again."
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = "Sign out failed. Please try again." }
                    finally { busy = false }
                }
            }
        }
        if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" },
            text = { Text(error) }, confirmButton = { TextButton({ error = "" }) { Text("OK") } })
        return
    }
    BackHandler(enabled = page != Page.Welcome) { back() }
    val accent = Color(0xff50608c)
    MaterialTheme(colorScheme = lightColorScheme(primary = accent, background = Color(0xfffaf7ff))) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding().imePadding()) {
            val height = maxHeight
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
                .padding(horizontal = 10.dp, vertical = 16.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(page.heading, fontSize = if (page == Page.Welcome) 32.sp else 28.sp)
                Spacer(Modifier.height(24.dp))
                if (page == Page.Welcome) {
                    if (initFailed) {
                        Text("Unable to load your sign-in session. Check your connection and retry.")
                        TextButton({ initAttempt++ }) { Text("Retry") }
                    } else if (client == null) {
                        CircularProgressIndicator()
                    }
                    Button({ navigate(Page.Signup) }, Modifier.fillMaxWidth(), enabled = client != null) { Text("Get Started") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton({ navigate(Page.Login) }, Modifier.fillMaxWidth(), enabled = client != null) { Text("Already have an account") }
                } else {
                    if (page in listOf(Page.Login, Page.Signup, Page.Reset))
                        AuthField(if (page == Page.Reset) "Account Email" else "Email", email, { email = it }, KeyboardType.Email, !busy)
                    if (page in listOf(Page.Login, Page.Signup, Page.NewPassword))
                        AuthField("Password", password, { password = it }, KeyboardType.Password, !busy)
                    if (page == Page.Login) TextButton({ password = ""; navigate(Page.Reset) }, Modifier.align(Alignment.End), enabled = !busy) { Text("Forgot password?") }
                    if (page == Page.Profile) {
                        Surface(shape = CircleShape, color = Color(0xffe3e2ed)) {
                            Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                                Canvas(Modifier.size(42.dp)) {
                                    val ink = Color(0xff5c606b)
                                    drawCircle(ink, size.width * .19f, Offset(center.x, size.height * .30f))
                                    drawArc(ink, 180f, 180f, true, Offset(size.width * .08f, size.height * .53f), Size(size.width * .84f, size.height * .64f))
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        listOf("First Name", "Last Name", "Phone Number", "Nickname").forEachIndexed { i, label ->
                            AuthField(label, profile[i], { profile[i] = it }, if (i == 2) KeyboardType.Phone else KeyboardType.Text, !busy)
                        }
                    }
                    if (page == Page.Code) AuthField("Verification Code", code, { code = it }, KeyboardType.Number, !busy)
                    if (page == Page.Contact) AuthField("Verification Email", verificationEmail, { verificationEmail = it }, KeyboardType.Email, !busy)
                    if (page == Page.Method) methods.forEach { method ->
                        OutlinedButton({ submit(method) }, Modifier.fillMaxWidth(), enabled = !busy) { Text(method.loginHint.ifBlank { method.challengeChannel }) }
                    }
                    val validEmail = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
                    val valid = when (page) {
                        Page.Login, Page.Signup -> validEmail && password.isNotEmpty()
                        Page.Profile -> profile.all { it.isNotBlank() } && password.isNotEmpty()
                        Page.Reset -> validEmail
                        Page.Code -> code.isNotBlank()
                        Page.Contact -> methods.isNotEmpty() && Patterns.EMAIL_ADDRESS.matcher(verificationEmail.trim()).matches()
                        Page.NewPassword -> password.isNotEmpty()
                        else -> false
                    }
                    if (error.isNotEmpty()) Text(error, Modifier.padding(8.dp))
                    if (page != Page.Method) Button({ submit() }, Modifier.fillMaxWidth(), enabled = valid && !busy) {
                        Text(if (busy) "Please wait…" else when (page) {
                            Page.Signup -> "Sign Up"
                            Page.Profile -> "Continue"
                            Page.Reset, Page.Contact -> "Send Code"
                            Page.Code -> "Verify"
                            Page.NewPassword -> "Save Password"
                            else -> "Sign In"
                        })
                    }
                    TextButton(::back, enabled = !busy) { Text("Back") }
                }
            }
        }
    }
}

@Composable
private fun AuthField(label: String, value: String, change: (String) -> Unit, type: KeyboardType, enabled: Boolean) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None)
    Spacer(Modifier.height(10.dp))
}
