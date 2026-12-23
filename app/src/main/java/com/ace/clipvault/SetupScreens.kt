package com.ace.clipvault

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun RecoveryCodeBox(code: String) {
    KCard(accent = C.Gold) {
        Text(
            code, color = C.Gold, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
            fontSize = 23.sp, letterSpacing = 2.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}

@Composable
fun PinEntry(
    title: String,
    sub: String,
    pin: String,
    error: String,
    disabled: Boolean = false,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (onBack != null) {
            Box(Modifier.fillMaxWidth()) {
                PGhostButton("← BACK", onClick = onBack)
            }
            Spacer(Modifier.height(12.dp))
        }
        VaultIcon(78, glow = true)
        Spacer(Modifier.height(10.dp))
        Text(title, color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(sub, color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        PinDots(pin.length)
        Spacer(Modifier.height(10.dp))
        if (error.isNotEmpty()) {
            Text(error, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
        }
        PinPad(onDigit = onDigit, onBack = onBackspace, disabled = disabled)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SetupFlow(store: ClipStore, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var stage by remember { mutableStateOf("welcome") }
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(pin1) {
        if (stage == "pin1" && pin1.length == 6) {
            pin2 = ""
            error = ""
            stage = "pin2"
        }
    }
    LaunchedEffect(pin2) {
        if (stage == "pin2" && pin2.length == 6) {
            if (pin2 == pin1) {
                recoveryCode = store.createVault(pin1)
                stage = "recovery"
            } else {
                pin1 = ""
                pin2 = ""
                error = "PINs didn't match - try again"
                stage = "pin1"
            }
        }
    }

    when (stage) {
        "welcome" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(22.dp))
                VaultIcon(104, glow = true)
                Spacer(Modifier.height(12.dp))
                Text("CLIP VAULT", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = 2.sp)
                Text("SYSTEM INTERFACE · EVERY COPY KEPT", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(20.dp))
                KCard(accent = C.Mint) {
                    Text("[ SYSTEM WINDOW ]", color = C.Mint, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.2.sp)
                    Spacer(Modifier.height(8.dp))
                    for (line in listOf(
                        "Auto-saves copied text, links, codes and images",
                        "Smart categories: Links, Codes, Images, Text, Numbers",
                        "Favorites, pins, custom names, tags and colours",
                        "Search, one-tap copy back, share, QR codes",
                        "PIN + fingerprint lock, hidden clips, secret PIN",
                        "Encrypted backup, widget, Quick Settings tile",
                        "Phone only: no internet, no account, no Google Play"
                    )) {
                        Text("▸  $line", color = C.Text, fontSize = 12.sp, modifier = Modifier.padding(vertical = 3.dp))
                    }
                }
                Spacer(Modifier.height(18.dp))
                PButton("CREATE MY VAULT", modifier = Modifier.fillMaxWidth()) {
                    pin1 = ""
                    pin2 = ""
                    error = ""
                    stage = "pin1"
                }
                Spacer(Modifier.height(8.dp))
                Text("Everything stays on this phone. Nobody, not even Pally, can open your vault without the PIN or the recovery code.", color = C.Dim, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }
        "pin1" -> PinEntry(
            title = "CHOOSE A 6-DIGIT PIN",
            sub = "This unlocks your vault on this phone",
            pin = pin1,
            error = error,
            onDigit = { if (pin1.length < 6) pin1 += it },
            onBackspace = { pin1 = pin1.dropLast(1) },
            onBack = { stage = "welcome"; error = ""; pin1 = "" }
        )
        "pin2" -> PinEntry(
            title = "CONFIRM YOUR PIN",
            sub = "Type the same 6 digits again",
            pin = pin2,
            error = error,
            onDigit = { if (pin2.length < 6) pin2 += it },
            onBackspace = { pin2 = pin2.dropLast(1) },
            onBack = { stage = "pin1"; pin2 = ""; pin1 = ""; error = "" }
        )
        "recovery" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                VaultIcon(64)
                Spacer(Modifier.height(8.dp))
                Text("YOUR RECOVERY CODE", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("Shown once. Save it somewhere safe - it is the only way to reset your PIN if you forget it.", color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                RecoveryCodeBox(recoveryCode)
                Spacer(Modifier.height(12.dp))
                PGhostButton("COPY CODE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                    store.lastMsg = "Recovery code copied"
                    try {
                        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Clip Vault", recoveryCode))
                        store.lastSelfCopy = recoveryCode
                        store.lastSelfCopyAt = System.currentTimeMillis()
                    } catch (_: Throwable) {
                    }
                }
                Spacer(Modifier.height(10.dp))
                PButton("I SAVED IT - CONTINUE", modifier = Modifier.fillMaxWidth()) {
                    if (hasBiometric(ctx)) stage = "bio" else onDone()
                }
                Spacer(Modifier.height(10.dp))
                Text("Only a hash of this code is kept inside the vault. Write it down now: your PIN cannot be reset without it.", color = C.Dim, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }
        "bio" -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(30.dp))
                VaultIcon(84, glow = true)
                Spacer(Modifier.height(12.dp))
                Text("ADD FINGERPRINT UNLOCK?", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("Unlock Clip Vault with your fingerprint instead of typing the PIN. Your PIN still works, and you can turn this off later.", color = C.Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(22.dp))
                PButton("ENABLE FINGERPRINT", modifier = Modifier.fillMaxWidth()) {
                    store.setBiometric(true)
                    onDone()
                }
                Spacer(Modifier.height(10.dp))
                PGhostButton("NOT NOW", modifier = Modifier.fillMaxWidth()) {
                    store.setBiometric(false)
                    onDone()
                }
            }
        }
        else -> {
            Box(Modifier.fillMaxSize().background(C.Bg))
        }
    }
}
