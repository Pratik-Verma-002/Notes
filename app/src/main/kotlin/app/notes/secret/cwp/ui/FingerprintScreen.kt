package app.notes.secret.cwp.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay

private fun Context.findFragmentActivity(): FragmentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

private enum class SensorState { Ready, NotEnrolled, NoHardware, Unavailable, Unsupported }

private fun sensorState(context: Context): SensorState =
    when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> SensorState.Ready
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> SensorState.NotEnrolled
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> SensorState.NoHardware
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> SensorState.Unavailable
        else -> SensorState.Unsupported
    }

/**
 * White fingerprint page. It asks the system for the user's fingerprint (BiometricPrompt, BIOMETRIC_STRONG). On success
 * [onVerified] is called and the passcode step takes over. The app never sees fingerprint data, only the system's yes/no.
 */
@Composable
fun FingerprintScreen(onBack: () -> Unit, onVerified: () -> Unit) {
    val context = LocalContext.current
    val activity = remember { context.findFragmentActivity() }
    var sensor by remember { mutableStateOf(sensorState(context)) }
    var unlocked by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    // Re-check the sensor when the user comes back from Settings (e.g. after enrolling a fingerprint).
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) sensor = sensorState(context)
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    fun scan() {
        val host = activity
        if (host == null) {
            message = "Fingerprint is not available on this screen."
            return
        }
        message = null
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked = true
                message = null
                onVerified()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                message = when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED -> null
                    else -> errString.toString()
                }
            }

            override fun onAuthenticationFailed() {
                message = "Fingerprint not recognised. Try again."
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock with fingerprint")
            .setSubtitle("Confirm it's you to continue")
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        BiometricPrompt(host, ContextCompat.getMainExecutor(context), callback).authenticate(info)
    }

    // Ask for the fingerprint as soon as the page opens.
    LaunchedEffect(Unit) {
        if (!unlocked && sensor == SensorState.Ready) {
            delay(350)
            scan()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenHeader("Fingerprint", onBack = onBack)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val ready = sensor == SensorState.Ready
            val circle = when {
                unlocked -> SuccessGreen.copy(alpha = 0.14f)
                ready -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            Box(modifier = Modifier.size(140.dp).clip(CircleShape).background(circle), contentAlignment = Alignment.Center) {
                if (unlocked) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Verified", tint = SuccessGreen, modifier = Modifier.size(76.dp))
                } else {
                    Icon(
                        Icons.Outlined.Fingerprint, contentDescription = "Fingerprint",
                        tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(84.dp),
                    )
                }
            }

            val title = when {
                unlocked -> "Verified"
                ready -> "Use your fingerprint"
                sensor == SensorState.NotEnrolled -> "No fingerprint set up"
                sensor == SensorState.NoHardware -> "No fingerprint sensor"
                sensor == SensorState.Unavailable -> "Sensor not available"
                else -> "Fingerprint not supported"
            }
            val body = when {
                unlocked -> "Your fingerprint was recognised. Your protected content will appear on this page."
                ready -> "Place your finger on the sensor to open this page."
                sensor == SensorState.NotEnrolled -> "Add a fingerprint in your phone's settings (a screen lock is required), then come back."
                sensor == SensorState.NoHardware -> "This phone doesn't have a fingerprint sensor."
                sensor == SensorState.Unavailable -> "The sensor is busy or temporarily unavailable. Try again in a moment."
                else -> "This phone can't use strong biometric unlock for apps."
            }
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 28.dp))
            Text(body, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            message?.let {
                Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
            }

            Spacer(Modifier.height(28.dp))
            when {
                unlocked -> OutlinedButton(
                    onClick = { unlocked = false; message = null },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Lock again", fontWeight = FontWeight.SemiBold) }

                ready -> Button(
                    onClick = { scan() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Scan fingerprint", fontWeight = FontWeight.SemiBold) }

                else -> {
                    if (sensor == SensorState.NotEnrolled) {
                        Button(
                            onClick = {
                                val intent = if (Build.VERSION.SDK_INT >= 30) {
                                    Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                                        .putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)
                                } else {
                                    Intent(Settings.ACTION_SECURITY_SETTINGS)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("Set up fingerprint", fontWeight = FontWeight.SemiBold) }
                        Spacer(Modifier.height(10.dp))
                    }
                    OutlinedButton(
                        onClick = { sensor = sensorState(context) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Check again", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}
