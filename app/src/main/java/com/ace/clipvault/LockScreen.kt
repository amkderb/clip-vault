package com.ace.clipvault

import android.app.Activity
import android.content.DialogInterface
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.P)
fun showFingerprintPrompt(activity: Activity, onOk: () -> Unit, onFail: (String) -> Unit) {
    try {
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle("Unlock Clip Vault")
            .setSubtitle("Touch the fingerprint sensor")
            .setNegativeButton("Use PIN", activity.mainExecutor, DialogInterface.OnClickListener { _, _ -> })
            .build()
        prompt.authenticate(
            CancellationSignal(),
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onOk()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onFail(errString?.toString() ?: "Fingerprint cancelled")
                }
            }
        )
    } catch (_: Throwable) {
        onFail("Fingerprint not available")
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LockScreen(store: ClipStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("pin") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var recCode by remember { mutableStateOf("") }
    var newPin1 by remember { mutableStateOf("") }
    var newPin2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bioPrompted by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val bioAvail = remember { hasBiometric(ctx) }

    LaunchedEffect(store.lockoutUntil) {
        while (store.lockoutUntil > System.currentTimeMillis()) {
            now = System.currentTimeMillis()
            val left = ((store.lockoutUntil - now) / 1000L).toInt().coerceAtLeast(1)
            if (error.startsWith("TOO MANY")) error = "TOO MANY ATTEMPTS - WAIT ${left}s"
            kotlinx.coroutines.delay(500)
        }
        if (error.startsWith("TOO MANY")) error = ""
        now = System.currentTimeMillis()
    }

    LaunchedEffect(Unit) {
        if (!bioPrompted && mode == "pin" && store.biometricOn && bioAvail) {
            bioPrompted = true
            val act = ctx.findActivity()
            if (act != null && Build.VERSION.SDK_INT >= 28) {
                showFingerprintPrompt(act, {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            val ok = store.unlockWithBiometric()
                            busy = false
                            if (!ok) error = "Fingerprint failed - use your PIN"
                        }
                    }
                }, { msg -> if (!store.unlocked) error = msg })
            }
        }
    }

    LaunchedEffect(pin) {
        if (mode == "pin" && pin.length == 6 && !busy) {
            busy = true
            val ok = store.unlockWithPin(pin)
            busy = false
            if (!ok) {
                val wrong = store.incCounter("wrong_pin")
                if (wrong >= 3) store.awardEgg("wrong_pin_3")
                store.save()
                val left = store.lockoutLeftSec()
                error = if (left > 0) "TOO MANY ATTEMPTS - WAIT ${left}s" else "Wrong PIN - try again"
                pin = ""
            }
        }
    }
    LaunchedEffect(newPin1) {
        if (mode == "recoverPin1" && newPin1.length == 6) {
            newPin2 = ""
            error = ""
            mode = "recoverPin2"
        }
    }
    LaunchedEffect(newPin2) {
        if (mode == "recoverPin2" && newPin2.length == 6) {
            if (newPin2 == newPin1) {
                val ok = store.resetPinWithRecovery(recCode, newPin1)
                if (ok) {
                    mode = "pin"
                    pin = ""
                    error = ""
                } else {
                    error = "Couldn't reset the PIN - try again"
                    newPin1 = ""
                    newPin2 = ""
                    mode = "recoverPin1"
                }
            } else {
                error = "PINs didn't match - start again"
                newPin1 = ""
                newPin2 = ""
                mode = "recoverPin1"
            }
        }
    }

    when (mode) {
        "pin" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(14.dp))
                VaultIcon(88, glow = true)
                Spacer(Modifier.height(8.dp))
                Text(
                    "CLIP VAULT", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold,
                    fontSize = 30.sp, letterSpacing = 2.sp,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { store.awardEgg("lp_lock_title") }
                    )
                )
                Spacer(Modifier.height(2.dp))
                Text("[ SYSTEM LOCKED ]", color = C.Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Spacer(Modifier.height(4.dp))
                Text("ENTER YOUR PIN", color = C.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(12.dp))
                PinDots(pin.length)
                Spacer(Modifier.height(8.dp))
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = C.Mint, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("OPENING VAULT…", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (error.isNotEmpty()) {
                    Text(error, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                }
                PinPad(
                    onDigit = { if (pin.length < 6 && !busy && store.lockoutUntil <= System.currentTimeMillis()) { pin += it; error = "" } },
                    onBack = { if (!busy) pin = pin.dropLast(1) },
                    disabled = busy || store.lockoutUntil > System.currentTimeMillis()
                )
                Spacer(Modifier.height(10.dp))
                if (store.biometricOn && bioAvail) {
                    PButton("UNLOCK WITH FINGERPRINT", modifier = Modifier.fillMaxWidth()) {
                        if (busy) return@PButton
                        val act = ctx.findActivity()
                        val okOn = {
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    val ok = store.unlockWithBiometric()
                                    busy = false
                                    if (!ok) error = "Fingerprint failed - use your PIN"
                                }
                            }
                        }
                        if (act != null && Build.VERSION.SDK_INT >= 28) {
                            showFingerprintPrompt(act, okOn, { msg -> error = msg })
                        } else {
                            error = "Fingerprint not available"
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                PGhostButton("FORGOT PIN? USE RECOVERY CODE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                    recCode = ""
                    error = ""
                    mode = "recover"
                }
            }
        }
        "recover" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PGhostButton("← BACK", modifier = Modifier.fillMaxWidth()) {
                    mode = "pin"
                    error = ""
                }
                Spacer(Modifier.height(16.dp))
                VaultIcon(64)
                Spacer(Modifier.height(8.dp))
                Text("RECOVERY CODE", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                Spacer(Modifier.height(6.dp))
                Text("Enter the recovery code you saved when you set up Clip Vault. It resets your PIN without losing anything in the vault.", color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                KField(recCode, { recCode = it; error = "" }, "Recovery code", "Recovery code field")
                Spacer(Modifier.height(8.dp))
                if (error.isNotEmpty()) Text(error, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                PButton("CHECK CODE", modifier = Modifier.fillMaxWidth()) {
                    if (store.verifyRecovery(recCode)) {
                        newPin1 = ""
                        newPin2 = ""
                        error = ""
                        mode = "recoverPin1"
                    } else {
                        error = "That recovery code doesn't match"
                    }
                }
            }
        }
        "recoverPin1" -> PinEntry(
            title = "CHOOSE A NEW PIN",
            sub = "Pick a new 6-digit PIN for your vault",
            pin = newPin1,
            error = error,
            onDigit = { if (newPin1.length < 6) newPin1 += it },
            onBackspace = { newPin1 = newPin1.dropLast(1) },
            onBack = { mode = "recover"; error = "" }
        )
        "recoverPin2" -> PinEntry(
            title = "CONFIRM NEW PIN",
            sub = "Type the same 6 digits again",
            pin = newPin2,
            error = error,
            onDigit = { if (newPin2.length < 6) newPin2 += it },
            onBackspace = { newPin2 = newPin2.dropLast(1) },
            onBack = { newPin1 = ""; newPin2 = ""; error = ""; mode = "recoverPin1" }
        )
        else -> {}
    }
}
