package com.ace.clipvault

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoriesScreen(store: ClipStore) {
    val rev = store.rev
    val ctx = LocalContext.current
    var newName by remember { mutableStateOf("") }
    var colorIdx by remember { mutableStateOf(0) }
    var colourFor by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "CATEGORIES", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                modifier = Modifier.weight(1f).combinedClickable(onClick = {}, onLongClick = { store.awardEgg("lp_cat_title") })
            )
            Text("${store.clips.size} CLIPS", color = C.Muted, fontSize = 11.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            KCard(accent = C.Mint) {
                SectionTitle("NEW CUSTOM CATEGORY", color = C.Mint)
                KField(newName, { newName = it }, "Category name", "New category name")
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    for (i in C.ColorNames.indices) {
                        PChip(C.ColorNames[i], colorIdx == i, C.byIdx(i)) { colorIdx = i }
                    }
                }
                Spacer(Modifier.height(8.dp))
                PButton("ADD CATEGORY", modifier = Modifier.fillMaxWidth()) {
                    if (store.addCustomCat(newName, colorIdx)) {
                        newName = ""
                        colorIdx = (colorIdx + 1) % C.AppColors.size
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionTitle("BUILT-IN CATEGORIES", right = "AUTO-SORTED")
            for (b in BUILTIN_CATS) {
                val name = b.first
                val col = CatColors.colorOf(name, store.customCats)
                val count = store.clips.count { it.category == name }
                KCard(accent = col) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RankBadge(CatColors.rankOf(name, store.customCats), col, 26)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(builtinFull(name), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("Auto-detected clips", color = C.Muted, fontSize = 10.sp)
                        }
                        Text("$count", color = col, fontSize = 16.sp, fontWeight = FontWeight.Black)
                        if (count > 0) {
                            Spacer(Modifier.width(8.dp))
                            SmallBtn("SHARE", col) {
                                shareCategoryClips(ctx, store, store.clips.filter { it.category == name && (!it.hidden || store.hiddenUnlocked) })
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SmallBtn("COLOUR", col) { colourFor = if (colourFor == name) null else name }
                    if (colourFor == name) {
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            for (i in C.ColorNames.indices) {
                                PChip(C.ColorNames[i], false, C.byIdx(i)) {
                                    store.setCatColor(name, i)
                                    colourFor = null
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (store.customCats.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                SectionTitle("CUSTOM CATEGORIES")
                for (cc in store.customCats.toList()) {
                    val col = CatColors.colorOf(cc.name, store.customCats)
                    val count = store.clips.count { it.category == cc.name }
                    KCard(accent = col) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RankBadge(CatColors.rankOf(cc.name, store.customCats), col, 26)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(cc.name, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("$count clip(s)", color = C.Muted, fontSize = 10.sp)
                            }
                            SmallBtn("SHARE", col) {
                                shareCategoryClips(ctx, store, store.clips.filter { it.category == cc.name && (!it.hidden || store.hiddenUnlocked) })
                            }
                            Spacer(Modifier.width(4.dp))
                            SmallBtn("REMOVE", C.Danger) { store.removeCustomCat(cc.name) }
                        }
                        Spacer(Modifier.height(6.dp))
                        SmallBtn("COLOUR", col) { colourFor = if (colourFor == cc.name) null else cc.name }
                        if (colourFor == cc.name) {
                            Spacer(Modifier.height(4.dp))
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                for (i in C.ColorNames.indices) {
                                    PChip(C.ColorNames[i], false, C.byIdx(i)) {
                                        store.setCatColor(cc.name, i)
                                        colourFor = null
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ActivityScreen(store: ClipStore) {
    val rev = store.rev
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "ACTIVITY", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                modifier = Modifier.weight(1f).combinedClickable(onClick = {}, onLongClick = { store.awardEgg("lp_act_title") })
            )
            PGhostButton("CLEAR LOG", onClick = { store.clearLog() })
        }
        Text("Paste & usage log · ${store.log.size} events", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
        if (store.log.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                VaultIcon(54)
                Spacer(Modifier.height(8.dp))
                Text("No activity yet", color = C.Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Copies, copies back, edits and deletes show up here", color = C.Muted, fontSize = 11.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(store.log.toList()) { e ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(3.dp)).background(C.Card)
                            .border(1.dp, C.Border, RoundedCornerShape(3.dp)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.width(3.dp).height(26.dp).background(if (e.action.contains("COPIED")) C.Mint else C.Gold))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.action, color = C.Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            Text(if (e.title.isBlank()) "(vault)" else e.title, color = C.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(ClipUtil.timeAgo(e.at), color = C.Dim, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MoreScreen(store: ClipStore, onNav: (Route) -> Unit) {
    val rev = store.rev
    val ctx = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var verTaps by remember { mutableStateOf(0) }
    val bioAvail = remember { hasBiometric(ctx) }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        Text(
            "SETTINGS", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            modifier = Modifier.padding(bottom = 10.dp).combinedClickable(onClick = {}, onLongClick = { store.awardEgg("lp_more_title") })
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionTitle("SECURITY")
            KCard {
                PButton("LOCK NOW", modifier = Modifier.fillMaxWidth()) { store.lock() }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Instant lock when leaving", "Locks when the app leaves the screen or the phone sleeps (pick a delay below)", store.lockOnLeave) { store.changeLockOnLeave(it) }
                if (store.lockOnLeave) {
                    Text("LOCK DELAY AFTER LEAVING", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        PChip("INSTANT", store.lockDelaySec == 0, C.Mint) { store.setLockDelay(0) }
                        PChip("15 SEC", store.lockDelaySec == 15, C.Mint) { store.setLockDelay(15) }
                        PChip("30 SEC", store.lockDelaySec == 30, C.Mint) { store.setLockDelay(30) }
                        PChip("1 MIN", store.lockDelaySec == 60, C.Mint) { store.setLockDelay(60) }
                        PChip("5 MIN", store.lockDelaySec == 300, C.Mint) { store.setLockDelay(300) }
                        PChip("15 MIN", store.lockDelaySec == 900, C.Mint) { store.setLockDelay(900) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("AUTO-LOCK WHEN IDLE", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Locks the vault if it sits open with no taps for this long.", color = C.Muted, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        PChip("OFF", store.idleLockMin == 0, C.Mint) { store.setIdleLock(0) }
                        PChip("1M", store.idleLockMin == 1, C.Mint) { store.setIdleLock(1) }
                        PChip("5M", store.idleLockMin == 5, C.Mint) { store.setIdleLock(5) }
                        PChip("15M", store.idleLockMin == 15, C.Mint) { store.setIdleLock(15) }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (bioAvail) {
                    SwitchRow("Fingerprint unlock", "Use the sensor instead of your PIN", store.biometricOn) { store.setBiometric(it) }
                } else {
                    Text("Fingerprint unlock is not available on this phone (no enrolled fingerprint).", color = C.Dim, fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PGhostButton("CHANGE PIN", modifier = Modifier.weight(1f)) { onNav(Route.ChangePin) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("HIDDEN PIN", modifier = Modifier.weight(1f), fg = C.Violet) { onNav(Route.HiddenPin) }
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("THEME")
            KCard(accent = C.Mint) {
                Text("Solo Leveling System palettes - the whole vault changes colour", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    for (i in C.ThemeNames.indices) {
                        val tc = when (i) { 0 -> C.Cyan; 1 -> C.Gold; 2 -> C.Violet; else -> C.Danger }
                        PChip(C.ThemeNames[i], store.themeIdx == i, tc) { store.setTheme(i) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Current: ${C.ThemeNames[store.themeIdx]}", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("CAPTURE")
            val a11yOn = isAccessibilityOn(ctx)
            KCard(accent = if (store.watchOn) C.Mint else C.Border) {
                Text(
                    if (store.watchOn) "Clipboard watcher: ON" else "Clipboard watcher: OFF",
                    color = if (store.watchOn) C.Mint else C.Orange, fontSize = 14.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                SwitchRow("Auto-save clipboard", "Save every copy while the watcher runs (shows a notification)", store.watchOn) { store.setWatch(it) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Android 10+ blocks apps from reading the clipboard in the background. So Clip Vault saves every copy when you open it, when you share to it, from the Quick Settings tile, and while its watcher or accessibility helper is allowed by your phone.",
                    color = C.Muted, fontSize = 11.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Accessibility helper: " + if (a11yOn) "ON" else "OFF",
                    color = if (a11yOn) C.Mint else C.Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    "1. Tap OPEN ACCESSIBILITY SETTINGS below. 2. Choose Installed apps, then Clip Vault. 3. Turn Clip Vault on and confirm. 4. Come back here - this line should read ON. The helper saves copies the moment they happen in other apps, even on Android 10+ where the watcher alone is limited.",
                    color = C.Muted, fontSize = 11.sp
                )
                Spacer(Modifier.height(8.dp))
                PButton("OPEN ACCESSIBILITY SETTINGS", modifier = Modifier.fillMaxWidth()) {
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Throwable) {
                        store.lastMsg = "Couldn't open settings"
                    }
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("QUICK SETTINGS TILE", modifier = Modifier.fillMaxWidth(), fg = C.Mint) {
                    store.lastMsg = "Add the 'Save clipboard' tile from Quick Settings"
                }
                Spacer(Modifier.height(4.dp))
                Text("Tile: edit Quick Settings → add 'Save clipboard'. Share any text or image to Clip Vault from another app, or long-press the app icon for Quick note.", color = C.Dim, fontSize = 10.sp)
                Spacer(Modifier.height(8.dp))
                Text("IMAGE QUALITY", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(4.dp))
                Text("How big and sharp copied images are saved. SMALL saves the most space.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("SMALL", store.imageQualityIdx == 0, C.Cyan) { store.setImageQuality(0) }
                    PChip("NORMAL", store.imageQualityIdx == 1, C.Cyan) { store.setImageQuality(1) }
                    PChip("SHARP", store.imageQualityIdx == 2, C.Cyan) { store.setImageQuality(2) }
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("FEEDBACK")
            KCard {
                SwitchRow("Haptics (vibration)", "Small buzz when a clip lands or a button answers", store.feedbackOn) { store.setHaptics(it) }
                SwitchRow("Sound on save", "Short beep when a clip lands", store.soundOn) { store.setSound(it) }
                SwitchRow("Shake to save", "Shake the phone to save the current clipboard while the watcher runs", store.shakeOn) { store.setShake(it) }
                SwitchRow("Pinned clip in notifications", "Show the pinned clip with a COPY button in the watcher notification", store.notifyPinned) { store.changeNotifyPinned(it) }
                Spacer(Modifier.height(8.dp))
                Text("CLIPBOARD AUTO-CLEAR", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(4.dp))
                Text("After you copy a clip back out, your phone's clipboard wipes itself after this long so the text doesn't hang around for other apps.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("OFF", store.clipClearSec == 0, C.Mint) { store.setClipClear(0) }
                    PChip("15 SEC", store.clipClearSec == 15, C.Mint) { store.setClipClear(15) }
                    PChip("60 SEC", store.clipClearSec == 60, C.Mint) { store.setClipClear(60) }
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("APPEARANCE", color = C.Gold)
            KCard(accent = C.Gold) {
                Text("TEXT SIZE", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("SMALL", store.textScaleIdx == 0, C.Gold) { store.setTextScale(0) }
                    PChip("NORMAL", store.textScaleIdx == 1, C.Gold) { store.setTextScale(1) }
                    PChip("LARGE", store.textScaleIdx == 2, C.Gold) { store.setTextScale(2) }
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Compact cards", "One-line clip cards with no preview text - more clips on screen", store.compactCards) { store.setCompactOn(it) }
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("EASTER EGGS", color = C.Violet)
            KCard(accent = C.Violet) {
                Row(Modifier.fillMaxWidth().combinedClickable(onClick = { onNav(Route.EggsLog) }, onLongClick = { store.awardEgg("lp_counter") }), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("EGGS FOUND", color = C.Violet, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text("${store.eggsFound.size} / ${Eggs.total()}", color = C.Gold, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    }
                    PGhostButton("EGGS LOG", fg = C.Gold, onClick = { onNav(Route.EggsLog) })
                }
                Spacer(Modifier.height(4.dp))
                Text("One egg is featured every day with a hint. Found ones get scratched off the log.", color = C.Muted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("VAULT TOOLS", color = C.Cyan)
            KCard(accent = C.Cyan) {
                Row(Modifier.fillMaxWidth()) {
                    PGhostButton("STATS", modifier = Modifier.weight(1f), fg = C.Cyan) { onNav(Route.Stats) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("DUPLICATES", modifier = Modifier.weight(1f), fg = C.Gold) { onNav(Route.Duplicates) }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    PGhostButton("TIMELINE", modifier = Modifier.weight(1f), fg = C.Mint) { onNav(Route.Timeline) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("AUTO-TAG", modifier = Modifier.weight(1f), fg = C.Lime) { onNav(Route.AutoTag) }
                }
                Spacer(Modifier.height(6.dp))
                PGhostButton("SNIPPETS (" + store.snippets.size + ")", modifier = Modifier.fillMaxWidth(), fg = C.Cyan) { onNav(Route.Snippets) }
                Spacer(Modifier.height(6.dp))
                PGhostButton("TRASH (" + store.trash.size + ")", modifier = Modifier.fillMaxWidth(), fg = C.Orange) { onNav(Route.Trash) }
                Spacer(Modifier.height(6.dp))
                Text("Stats: totals, categories, streak, most used clip and last backup. Duplicates: copies of the same clip (and near-identical images) you can clean up. Snippets: reusable text you drop into a clip. Trash: deleted clips wait here for 30 days.", color = C.Muted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("BACKUP & DATA")
            KCard {
                SwitchRow("Backup reminder", "Shows a reminder on the clip list when the last encrypted backup is older than the interval below", store.backupReminderOn) { store.setBackupReminder(it) }
                Spacer(Modifier.height(4.dp))
                Text("REMIND EVERY", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("7 DAYS", store.backupDays == 7, C.Gold) { store.changeBackupDays(7) }
                    PChip("14 DAYS", store.backupDays == 14, C.Gold) { store.changeBackupDays(14) }
                    PChip("30 DAYS", store.backupDays == 30, C.Gold) { store.changeBackupDays(30) }
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("ENCRYPTED BACKUP", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { onNav(Route.Backup) }
                Spacer(Modifier.height(8.dp))
                if (!confirmClear) {
                    PGhostButton("CLEAR ALL CLIPS", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { confirmClear = true }
                } else {
                    Text("CLEAR EVERYTHING?", color = C.Danger, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("YES, CLEAR ALL", modifier = Modifier.weight(1f), bg = C.Danger, fg = C.Text) {
                            store.clearAll()
                            confirmClear = false
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { confirmClear = false }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            Box(
                Modifier.fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            verTaps += 1
                            if (verTaps >= 7) store.awardEgg("version_7")
                            if (verTaps >= 14) store.awardEgg("version_14")
                        },
                        onLongClick = { store.awardEgg("version_long") }
                    ).padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("CLIP VAULT v" + BuildConfig.VERSION_NAME, color = C.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text("System interface · on-phone only · no internet permission · no account · never Google Play", color = C.Dim, fontSize = 9.sp, textAlign = TextAlign.Center)
                    Text("// the vault has no exit, only more clips", color = C.Dim, fontSize = 9.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BackupScreen(store: ClipStore, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var expPw by remember { mutableStateOf("") }
    var expPath by remember { mutableStateOf("") }
    var expErr by remember { mutableStateOf("") }
    var importRaw by remember { mutableStateOf("") }
    var importName by remember { mutableStateOf("") }
    var impPw by remember { mutableStateOf("") }
    var impErr by remember { mutableStateOf("") }
    var impMsg by remember { mutableStateOf("") }
    var csvPath by remember { mutableStateOf("") }
    var txtPath by remember { mutableStateOf("") }
    var zipPath by remember { mutableStateOf("") }
    var zipPw by remember { mutableStateOf("") }
    var zipErr by remember { mutableStateOf("") }
    var encZipPath by remember { mutableStateOf("") }
    var zipReplace by remember { mutableStateOf(false) }
    var encZipFile by remember { mutableStateOf<File?>(null) }
    var encZipName by remember { mutableStateOf("") }
    var settingsPath by remember { mutableStateOf("") }
    var settingsRaw by remember { mutableStateOf("") }
    var settingsName by remember { mutableStateOf("") }
    var settingsMsg by remember { mutableStateOf("") }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && expPath.isNotEmpty()) {
            try {
                val name = File(expPath).name
                val resolver = ctx.contentResolver
                val docUri = android.provider.DocumentsContract.createDocument(resolver, uri, "application/octet-stream", name)
                if (docUri != null) {
                    resolver.openOutputStream(docUri)?.use { out -> File(expPath).inputStream().use { it.copyTo(out) } }
                    store.lastMsg = "Backup copied to folder"
                } else {
                    store.lastMsg = "Couldn't write to that folder"
                }
            } catch (_: Throwable) {
                store.lastMsg = "Couldn't write to that folder"
            }
        }
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val tmp = File(ctx.cacheDir, "cv_import.zip")
                ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
                val n = store.importZip(tmp, zipReplace)
                if (n == null) {
                    impErr = "Not a Clip Vault zip bundle"
                    impMsg = ""
                } else {
                    impMsg = if (zipReplace) "Replaced the vault with $n clips" else "Imported $n clips from zip"
                    impErr = ""
                }
                try { tmp.delete() } catch (_: Throwable) {}
            } catch (_: Throwable) {
                impErr = "Couldn't read that zip"
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                importRaw = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                importName = uri.lastPathSegment ?: "backup file"
                impErr = if (importRaw.isEmpty()) "That file is empty" else ""
                impMsg = ""
            } catch (_: Throwable) {
                impErr = "Couldn't read that file"
            }
        }
    }
    val encZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val tmp = File(ctx.cacheDir, "cv_import_enc.cvzip")
                ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
                encZipFile = tmp
                encZipName = uri.lastPathSegment ?: "encrypted zip"
                impErr = ""
                impMsg = ""
            } catch (_: Throwable) {
                impErr = "Couldn't read that file"
            }
        }
    }
    val settingsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                settingsRaw = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                settingsName = uri.lastPathSegment ?: "settings file"
                settingsMsg = if (settingsRaw.isEmpty()) "That file is empty" else ""
            } catch (_: Throwable) {
                settingsMsg = "Couldn't read that file"
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(3.dp)).background(C.Card2).border(1.dp, C.Border, RoundedCornerShape(3.dp)).clickScale { onBack() }.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text("← BACK", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "ENCRYPTED BACKUP", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { store.awardEgg("lp_backup_title") })
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            KCard(accent = C.Mint) {
                SectionTitle("EXPORT", color = C.Mint)
                Text("Write an encrypted copy of every clip and image to a file. It opens only with the backup password you type here - nobody can reset it.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                KField(expPw, { expPw = it; expErr = "" }, "Backup password (min 4)", "Export password field", secret = true)
                if (expErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(expErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                PButton("EXPORT BACKUP", modifier = Modifier.fillMaxWidth()) {
                    if (expPw.length < 4) {
                        expErr = "Use at least 4 characters"
                    } else {
                        val p = store.exportBackup(expPw)
                        if (p == null) {
                            expErr = "Couldn't write the backup"
                        } else {
                            expPath = p
                            expErr = ""
                            store.lastMsg = "[SYSTEM] Backup saved"
                        }
                    }
                }
                if (expPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved backup:", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(File(expPath).name, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(expPath, color = C.Dim, fontSize = 9.sp)
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("SHARE BACKUP", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                        try {
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(expPath))
                            val i = Intent(Intent.ACTION_SEND).apply {
                                type = "application/octet-stream"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            store.awardEgg("backup_share")
                            ctx.startActivity(Intent.createChooser(i, "Share backup"))
                        } catch (_: Throwable) {
                            store.lastMsg = "Couldn't share"
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    PGhostButton("SAVE COPY TO FOLDER", modifier = Modifier.fillMaxWidth(), fg = C.Cyan) {
                        try { folderPicker.launch(null) } catch (_: Throwable) { store.lastMsg = "Couldn't open folders" }
                    }
                    Text("Writes the same encrypted .cvault file into a folder you pick, like Downloads or a Drive folder, so it survives a wipe.", color = C.Dim, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Cyan) {
                SectionTitle("PLAIN EXPORT", color = C.Cyan)
                Text("Unencrypted copies of your clips for spreadsheets or notes. Anyone who opens the file can read them. Hidden clips stay out while the hidden PIN is locked.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PButton("EXPORT CSV", modifier = Modifier.weight(1f)) {
                        val p = store.exportCsv()
                        if (p == null) store.lastMsg = "Couldn't write the CSV" else { csvPath = p; store.lastMsg = "CSV exported" }
                    }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("EXPORT TXT", modifier = Modifier.weight(1f), fg = C.Cyan) {
                        val p = store.exportTxt()
                        if (p == null) store.lastMsg = "Couldn't write the TXT" else { txtPath = p; store.lastMsg = "TXT exported" }
                    }
                }
                if (csvPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved CSV: " + File(csvPath).name, color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    PGhostButton("SHARE CSV", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { shareFile(ctx, store, csvPath, "text/csv", "Share CSV") }
                }
                if (txtPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved TXT: " + File(txtPath).name, color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    PGhostButton("SHARE TXT", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { shareFile(ctx, store, txtPath, "text/plain", "Share TXT") }
                }
                Spacer(Modifier.height(8.dp))
                PButton("EXPORT ZIP", modifier = Modifier.fillMaxWidth(), bg = C.Gold) {
                    val p = store.exportZip()
                    if (p == null) store.lastMsg = "Couldn't write the ZIP" else { zipPath = p; store.lastMsg = "Zip bundle exported" }
                }
                Text("Full zip bundle: every clip and its image files in one .zip for moving to a new phone. Unencrypted, so keep it private.", color = C.Muted, fontSize = 11.sp)
                if (zipPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved ZIP: " + File(zipPath).name, color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    PGhostButton("SHARE ZIP", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { shareFile(ctx, store, zipPath, "application/zip", "Share ZIP") }
                }
                Spacer(Modifier.height(10.dp))
                SectionTitle("ENCRYPTED ZIP", color = C.Gold)
                Text("The same full zip (clips and image files) locked with a password, saved as a .cvzip. Nothing inside can be read without the password.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                KField(zipPw, { zipPw = it; zipErr = "" }, "Zip password (min 4)", "Zip password field", secret = true)
                if (zipErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(zipErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                PButton("EXPORT ENCRYPTED ZIP", modifier = Modifier.fillMaxWidth()) {
                    if (zipPw.length < 4) {
                        zipErr = "Use at least 4 characters"
                    } else {
                        val p = store.exportZipEncrypted(zipPw)
                        if (p == null) zipErr = "Couldn't write the encrypted zip" else { encZipPath = p; zipErr = "" }
                    }
                }
                if (encZipPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved ENCRYPTED ZIP: " + File(encZipPath).name, color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    PGhostButton("SHARE ENCRYPTED ZIP", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { shareFile(ctx, store, encZipPath, "application/octet-stream", "Share encrypted zip") }
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Gold) {
                SectionTitle("IMPORT")
                Text("Pick a Clip Vault .cvault backup, .zip bundle or .cvzip and enter its password. MERGE adds to this vault; REPLACE clears this vault first (old clips go to Trash).", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PChip("MERGE", !zipReplace, C.Mint) { zipReplace = false }
                    PChip("REPLACE", zipReplace, C.Danger) { zipReplace = true }
                }
                Spacer(Modifier.height(4.dp))
                PGhostButton("CHOOSE BACKUP FILE", modifier = Modifier.fillMaxWidth()) { picker.launch(arrayOf("*/*")) }
                Spacer(Modifier.height(6.dp))
                PGhostButton("CHOOSE ZIP BUNDLE", modifier = Modifier.fillMaxWidth(), fg = C.Cyan) { zipPicker.launch(arrayOf("*/*")) }
                Spacer(Modifier.height(6.dp))
                PGhostButton("CHOOSE ENCRYPTED ZIP", modifier = Modifier.fillMaxWidth(), fg = C.Cyan) { encZipPicker.launch(arrayOf("*/*")) }
                if (encZipName.isNotEmpty() && encZipFile != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Encrypted zip: $encZipName", color = C.Mint, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    KField(impPw, { impPw = it; impErr = "" }, "Backup password", "Import password field", secret = true)
                    Spacer(Modifier.height(8.dp))
                    PButton("IMPORT ENCRYPTED ZIP", modifier = Modifier.fillMaxWidth()) {
                        val n = store.importEncryptedZip(encZipFile!!, impPw, zipReplace)
                        if (n == null) {
                            impErr = "Wrong password or not a Clip Vault encrypted zip"
                        } else {
                            impMsg = if (zipReplace) "Replaced the vault with $n clips" else "Imported $n clips from encrypted zip"
                            impErr = ""
                            encZipFile = null
                            encZipName = ""
                        }
                    }
                }
                if (importName.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("File: $importName", color = C.Mint, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    KField(impPw, { impPw = it; impErr = "" }, "Backup password", "Import password field", secret = true)
                    Spacer(Modifier.height(8.dp))
                    PButton("IMPORT & MERGE", modifier = Modifier.fillMaxWidth()) {
                        val n = store.importBackup(importRaw, impPw)
                        if (n == null) {
                            impErr = "Wrong password or not a Clip Vault backup"
                        } else {
                            impMsg = "Imported $n clips"
                            impErr = ""
                            importRaw = ""
                        }
                    }
                }
                if (impErr.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(impErr, color = C.Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (impMsg.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(impMsg, color = C.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Cyan) {
                SectionTitle("SETTINGS BACKUP", color = C.Cyan)
                Text("Save your settings (theme, lock options, haptics, auto-tag rules, snippets, smart folders, categories) as a small JSON file. It holds no clips and no PINs.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                PButton("EXPORT SETTINGS JSON", modifier = Modifier.fillMaxWidth()) {
                    val p = store.exportSettingsJson()
                    if (p == null) store.lastMsg = "Couldn't write settings" else settingsPath = p
                }
                if (settingsPath.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved SETTINGS: " + File(settingsPath).name, color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    PGhostButton("SHARE SETTINGS JSON", modifier = Modifier.fillMaxWidth(), fg = C.Gold) { shareFile(ctx, store, settingsPath, "application/json", "Share settings") }
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("CHOOSE SETTINGS FILE", modifier = Modifier.fillMaxWidth(), fg = C.Cyan) { settingsPicker.launch(arrayOf("*/*")) }
                if (settingsName.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("File: $settingsName", color = C.Mint, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    PButton("IMPORT SETTINGS", modifier = Modifier.fillMaxWidth()) {
                        if (store.importSettingsJson(settingsRaw)) {
                            settingsMsg = "Settings imported"
                            settingsRaw = ""
                        } else {
                            settingsMsg = "Not a Clip Vault settings file"
                        }
                    }
                }
                if (settingsMsg.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(settingsMsg, color = if (settingsMsg.startsWith("Settings imported")) C.Mint else C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun SnippetsScreen(store: ClipStore, onBack: () -> Unit) {
    val rev = store.rev
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("SNIPPETS", onBack = onBack, right = "${store.snippets.size} TEMPLATE(S)")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            KCard(accent = C.Cyan) {
                SectionTitle("NEW SNIPPET", color = C.Cyan)
                Text("Reusable text you can drop into any clip with one tap (address, signature, code block, reply you type a lot).", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                KField(name, { name = it }, "Snippet name", "Snippet name field")
                Spacer(Modifier.height(6.dp))
                KField(text, { text = it }, "Snippet text", "Snippet text field", multiline = true)
                Spacer(Modifier.height(8.dp))
                PButton("ADD SNIPPET", modifier = Modifier.fillMaxWidth()) {
                    if (store.addSnippet(name, text)) {
                        name = ""
                        text = ""
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionTitle("ACTIVE SNIPPETS", right = "TAP IN A CLIP", color = C.Cyan)
            if (store.snippets.isEmpty()) {
                KCard { Text("No snippets yet. Add one above, then open any clip and tap its chip under SNIPPETS.", color = C.Muted, fontSize = 12.sp) }
            } else {
                for ((i, sn) in store.snippets.toList().withIndex()) {
                    KCard(accent = C.Cyan) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(sn.name, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(sn.text.replace("\n", " "), color = C.Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(6.dp))
                            SmallBtn("REMOVE", C.Danger) { store.removeSnippet(i) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            Text("Snippets stay on this phone with the vault. Up to 20 are kept.", color = C.Dim, fontSize = 10.sp)
        }
    }
}

@Composable
fun QuickNoteScreen(store: ClipStore, onBack: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("QUICK NOTE", onBack = onBack)
        KCard(accent = C.Mint) {
            Text("[SYSTEM] Write anything, it saves as a Text clip", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            KField(text, { text = it }, "Note", "Quick note field", multiline = true)
            Spacer(Modifier.height(10.dp))
            PButton("SAVE NOTE", modifier = Modifier.fillMaxWidth()) {
                if (text.isNotBlank()) {
                    val c = store.captureText(text, "Quick note")
                    if (c != null) {
                        store.awardEgg("first_note")
                        val n = store.incCounter("notes")
                        if (n >= 5) store.awardEgg("note_5")
                        store.lastMsg = "[SYSTEM] Note saved"
                    }
                    onBack()
                } else {
                    store.lastMsg = "Write something first"
                }
            }
        }
    }
}

@Composable
fun ChangePinScreen(store: ClipStore, onBack: () -> Unit) {
    var stage by remember { mutableStateOf("old") }
    var oldPin by remember { mutableStateOf("") }
    var newPin1 by remember { mutableStateOf("") }
    var newPin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(newPin1) {
        if (stage == "new" && newPin1.length == 6) {
            newPin2 = ""
            error = ""
            stage = "confirm"
        }
    }
    LaunchedEffect(newPin2) {
        if (stage == "confirm" && newPin2.length == 6) {
            if (newPin2 != newPin1) {
                error = "PINs didn't match - start again"
                newPin1 = ""
                newPin2 = ""
                stage = "new"
            } else if (store.changePin(oldPin, newPin1)) {
                store.lastMsg = "[SYSTEM] PIN changed"
                onBack()
            } else {
                error = "Old PIN was wrong"
                oldPin = ""
                newPin1 = ""
                newPin2 = ""
                stage = "old"
            }
        }
    }
    when (stage) {
        "old" -> PinEntry(
            title = "ENTER CURRENT PIN",
            sub = "Check it is you before changing",
            pin = oldPin,
            error = error,
            onDigit = { if (oldPin.length < 6) oldPin += it },
            onBackspace = { oldPin = oldPin.dropLast(1) },
            onBack = onBack
        )
        "new" -> PinEntry(
            title = "CHOOSE A NEW PIN",
            sub = "6 new digits for your vault",
            pin = newPin1,
            error = error,
            onDigit = { if (newPin1.length < 6) newPin1 += it },
            onBackspace = { newPin1 = newPin1.dropLast(1) },
            onBack = { stage = "old"; newPin1 = ""; error = "" }
        )
        else -> PinEntry(
            title = "CONFIRM NEW PIN",
            sub = "Type the same 6 digits again",
            pin = newPin2,
            error = error,
            onDigit = { if (newPin2.length < 6) newPin2 += it },
            onBackspace = { newPin2 = newPin2.dropLast(1) },
            onBack = { stage = "new"; newPin2 = ""; newPin1 = ""; error = "" }
        )
    }
}

@Composable
fun HiddenPinScreen(store: ClipStore, onBack: () -> Unit) {
    val has = remember { store.hasHiddenPin() }
    var stage by remember { mutableStateOf(if (has) "verify" else "set1") }
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(p1) {
        if (stage == "set1" && p1.length == 6) {
            p2 = ""
            error = ""
            stage = "set2"
        }
    }
    LaunchedEffect(p2) {
        if (stage == "set2" && p2.length == 6) {
            if (p2 == p1) {
                store.setHiddenPin(p1)
                store.lastMsg = "[SYSTEM] Hidden PIN set"
                onBack()
            } else {
                error = "PINs didn't match - try again"
                p1 = ""
                p2 = ""
                stage = "set1"
            }
        }
    }
    when (stage) {
        "verify" -> PinEntry(
            title = "ENTER HIDDEN PIN",
            sub = "Unlocks your hidden clips until the app locks",
            pin = p1,
            error = error,
            onDigit = { if (p1.length < 6) p1 += it },
            onBackspace = { p1 = p1.dropLast(1) },
            onBack = onBack
        )
        "set1" -> PinEntry(
            title = "SET A HIDDEN PIN",
            sub = "A second secret 6-digit PIN for hidden clips",
            pin = p1,
            error = error,
            onDigit = { if (p1.length < 6) p1 += it },
            onBackspace = { p1 = p1.dropLast(1) },
            onBack = onBack
        )
        else -> PinEntry(
            title = "CONFIRM HIDDEN PIN",
            sub = "Type the same 6 digits again",
            pin = p2,
            error = error,
            onDigit = { if (p2.length < 6) p2 += it },
            onBackspace = { p2 = p2.dropLast(1) },
            onBack = { stage = "set1"; p2 = ""; p1 = ""; error = "" }
        )
    }
    // verify handling
    if (stage == "verify") {
        LaunchedEffect(p1) {
            if (p1.length == 6) {
                if (store.tryHiddenPin(p1)) {
                    store.lastMsg = "[SYSTEM] Hidden clips unlocked"
                    onBack()
                } else {
                    error = "Wrong hidden PIN - try again"
                    p1 = ""
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EggsLogScreen(store: ClipStore, onBack: () -> Unit) {
    LaunchedEffect(Unit) { store.awardEgg("egg_log_open") }
    val daily = Eggs.daily(store.eggsFound.keys)
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("EGGS", onBack = onBack, right = "${store.eggsFound.size}/${Eggs.total()}")
        KCard(accent = C.Violet) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("EGG OF THE DAY", color = C.Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Spacer(Modifier.height(3.dp))
                    if (daily != null) Text("HINT: ${daily.hint}", color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    else Text("All ${Eggs.total()} eggs found!", color = C.Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Find eggs in any order - each one is scratched off the log the moment you find it. The daily hint only picks from eggs you have not found yet.", color = C.Muted, fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(Eggs.all) { egg ->
                val ts = store.eggsFound[egg.id]
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 5.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (ts != null) C.Card else C.Bg2)
                        .border(1.dp, if (ts != null) C.Gold.copy(alpha = 0.5f) else C.Border, RoundedCornerShape(3.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (ts != null) "\u2713" else "?", color = if (ts != null) C.Gold else C.Dim, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (ts != null) egg.name else "???",
                        color = if (ts != null) C.Text else C.Muted,
                        fontSize = 12.sp, fontWeight = if (ts != null) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (ts != null) Text(ClipUtil.shortDate(ts), color = C.Dim, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
fun StatsScreen(store: ClipStore, onBack: () -> Unit) {
    LaunchedEffect(Unit) { store.awardEgg("stats_open") }
    val rev = store.rev
    val clips = store.clips
    val images = clips.count { it.imagePath != null }
    val texts = clips.size - images
    val favs = clips.count { it.favorite }
    val pinned = clips.count { it.pinned }
    val hidden = clips.count { it.hidden }
    val tagCount = clips.sumOf { it.tags.size }
    val uses = clips.sumOf { it.useCount }
    val top = clips.filter { !it.hidden || store.hiddenUnlocked }.maxByOrNull { it.useCount }
    val dups = store.duplicateGroups().sumOf { it.size - 1 }
    val oldest = clips.minByOrNull { it.createdAt }
    val newest = clips.maxByOrNull { it.createdAt }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("VAULT STATS", onBack = onBack, right = "${clips.size} CLIPS")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            KCard(accent = C.Mint) {
                SectionTitle("VAULT FILES", color = C.Mint)
                Row(Modifier.fillMaxWidth()) {
                    StatTile("CLIPS", "${clips.size}", C.Mint, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("TEXT", "$texts", C.Cyan, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("IMAGES", "$images", C.Violet, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    StatTile("FAVS", "$favs", C.Gold, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("PINNED", "$pinned", C.Gold, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("HIDDEN", "$hidden", C.Pink, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    StatTile("TAGS", "$tagCount", C.Lime, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("COPIES OUT", "$uses", C.Mint, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("DUPLICATES", "$dups", C.Orange, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    StatTile("STREAK", "${store.currentStreak()}d", C.Lime, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("BEST STREAK", "${store.bestStreak()}d", C.Gold, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatTile("TRASH", "${store.trash.size}", C.Orange, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Lime) {
                val kf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val lf = java.text.SimpleDateFormat("EEEEE", Locale.US)
                val counts = ArrayList<Int>()
                val labels = ArrayList<String>()
                var weekTotal = 0
                for (i in 6 downTo 0) {
                    val c2 = java.util.Calendar.getInstance()
                    c2.add(java.util.Calendar.DAY_OF_YEAR, -i)
                    val k = kf.format(Date(c2.timeInMillis))
                    val n = store.days[k] ?: 0
                    counts.add(n)
                    labels.add(lf.format(Date(c2.timeInMillis)).uppercase(Locale.US))
                    weekTotal += n
                }
                val maxN = (counts.maxOrNull() ?: 1).coerceAtLeast(1)
                SectionTitle("LAST 7 DAYS", right = "AVG " + "%.1f".format(Locale.US, weekTotal / 7f) + " / DAY", color = C.Lime)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    for (i in 0 until 7) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (counts[i] > 0) "${counts[i]}" else "", color = C.Lime, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Box(
                                Modifier.width(18.dp).height((8 + counts[i] * 52 / maxN).coerceAtMost(60).dp)
                                    .clip(RoundedCornerShape(2.dp)).background(if (counts[i] > 0) C.Lime else C.Card2)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(labels[i], color = C.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Clips saved each day · $weekTotal in the last week", color = C.Muted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Gold) {
                val ranked = store.allCategoryNames().map { name -> name to clips.count { c -> c.category == name } }.filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
                SectionTitle("TOP CATEGORIES", right = "BY SHARE", color = C.Gold)
                if (ranked.isEmpty()) {
                    Text("No clips yet", color = C.Muted, fontSize = 12.sp)
                } else {
                    for ((cn, n) in ranked) {
                        val col = CatColors.colorOf(cn, store.customCats)
                        val pct = if (clips.isNotEmpty()) Math.round(n * 100f / clips.size) else 0
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(cn, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(78.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(2.dp)).background(C.Card2)) {
                                Box(
                                    Modifier.fillMaxWidth((n.toFloat() / clips.size.coerceAtLeast(1)).coerceIn(0.05f, 1f)).height(10.dp)
                                        .background(col)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("$pct%", color = col, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Cyan) {
                SectionTitle("CATEGORY BREAKDOWN", right = "BY COUNT", color = C.Cyan)
                if (clips.isEmpty()) {
                    Text("No clips yet", color = C.Muted, fontSize = 12.sp)
                } else {
                    for (cn in store.allCategoryNames()) {
                        val n = clips.count { it.category == cn }
                        if (n == 0) continue
                        val col = CatColors.colorOf(cn, store.customCats)
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RankBadge(CatColors.rankOf(cn, store.customCats), col, 20)
                            Spacer(Modifier.width(6.dp))
                            Text(cn, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(78.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(2.dp)).background(C.Card2)) {
                                Box(
                                    Modifier.fillMaxWidth((n.toFloat() / clips.size).coerceIn(0.04f, 1f)).height(8.dp)
                                        .background(col)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("$n", color = col, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            KCard(accent = C.Gold) {
                SectionTitle("USAGE")
                StatLine("Most used", if (top != null && top.useCount > 0) "${top.displayName()} ×${top.useCount}" else "Nothing copied out yet")
                StatLine("Newest clip", newest?.let { ClipUtil.fullDate(it.createdAt) } ?: "-")
                StatLine("Oldest clip", oldest?.let { ClipUtil.fullDate(it.createdAt) } ?: "-")
                StatLine("Last backup", if (store.lastBackupAt > 0) ClipUtil.fullDate(store.lastBackupAt) else "Never - export one in Encrypted Backup")
                StatLine("Recent searches", "${store.searchHistory.size} saved")
                StatLine("Saved searches", "${store.savedFilters.size} saved")
                StatLine("Active days", "${store.activeDays()} day(s) with captures")
                StatLine("Current streak", "${store.currentStreak()} day(s), best ${store.bestStreak()}")
                StatLine("Eggs found", "${store.eggsFound.size} / ${Eggs.total()}")
                if (store.searchHistory.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    PGhostButton("CLEAR RECENT SEARCHES", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { store.clearSearchHistory() }
                }
                if (store.savedFilters.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    PGhostButton("CLEAR SAVED SEARCHES", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { store.clearSavedFilters() }
                }
                if (store.smartFolders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("SAVED SMART FOLDERS", color = C.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    for (f in store.smartFolders.toList()) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.name, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("search \"" + f.query + "\" · " + f.filter, color = C.Muted, fontSize = 10.sp)
                            }
                            SmallBtn("REMOVE", C.Danger) { store.removeSmartFolder(f.name) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(3.dp)).background(C.Card2)
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(3.dp)).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = color, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Text(label, color = C.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.Muted, fontSize = 11.sp, modifier = Modifier.width(110.dp))
        Text(value, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DuplicatesScreen(store: ClipStore, onBack: () -> Unit) {
    LaunchedEffect(Unit) { store.awardEgg("dupes_open") }
    val rev = store.rev
    var similar by remember { mutableStateOf(false) }
    val groups = store.duplicateGroups(similar)
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("DUPLICATES", onBack = onBack, right = "${groups.size} GROUP(S)")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
            PChip("EXACT", !similar, C.Orange) { similar = false }
            PChip("SIMILAR", similar, C.Gold) {
                similar = true
                store.awardEgg("similar_toggle")
            }
        }
        Text(if (similar) "SIMILAR ignores capitals, spaces, punctuation and link tracking, so near-copies group together." else "EXACT matches clips with the same text or the same image. Switch to SIMILAR for near-copies.", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
        if (groups.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                VaultIcon(54)
                Spacer(Modifier.height(8.dp))
                Text(if (similar) "NO SIMILAR CLIPS" else "NO DUPLICATES", color = C.Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(if (similar) "Nothing in the vault looks like a near-copy" else "Every clip in the vault is one of a kind", color = C.Muted, fontSize = 11.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(groups.size) { gi ->
                    val group = groups[gi]
                    KCard(accent = C.Orange) {
                        SectionTitle(if (similar) "SIMILAR CLIP ×${group.size}" else "SAME CLIP ×${group.size}", right = "KEEP ONE", color = C.Orange)
                        for (c in group) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.displayName(), color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${c.category} · ${ClipUtil.timeAgo(c.createdAt)} · used ${c.useCount}×", color = C.Muted, fontSize = 10.sp)
                                }
                                Spacer(Modifier.width(6.dp))
                                SmallBtn("KEEP THIS", C.Mint) { store.removeDuplicatesInGroup(c.id, group.map { it.id }) }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
fun TrashScreen(store: ClipStore, onBack: () -> Unit) {
    LaunchedEffect(Unit) { store.awardEgg("trash_open") }
    val rev = store.rev
    var tq by remember { mutableStateOf("") }
    val all = store.trash.toList()
    val ql = tq.trim().lowercase()
    val list = if (ql.isEmpty()) all else all.filter {
        it.clip.displayName().lowercase().contains(ql) || it.clip.text.lowercase().contains(ql) || it.clip.category.lowercase().contains(ql)
    }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("TRASH", onBack = onBack, right = "${all.size} ITEM(S)")
        Text("Deleted clips wait here for 30 days. Restore one or empty the trash for good.", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
        if (all.isNotEmpty()) {
            KField(tq, { tq = it }, "Search trash", "Search trash field")
            Spacer(Modifier.height(8.dp))
        }
        if (list.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                VaultIcon(54)
                Spacer(Modifier.height(8.dp))
                Text(if (all.isEmpty()) "TRASH IS EMPTY" else "NO MATCHES IN TRASH", color = C.Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(if (all.isEmpty()) "Nothing waiting to come back" else "Try another word or clear the search", color = C.Muted, fontSize = 11.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(list.size) { ti ->
                    val e = list[ti]
                    KCard(accent = C.Orange) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.clip.displayName(), color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${e.clip.category} · deleted ${ClipUtil.timeAgo(e.deletedAt)}", color = C.Muted, fontSize = 10.sp)
                            }
                            Spacer(Modifier.width(6.dp))
                            SmallBtn("RESTORE", C.Mint) { store.restoreTrashEntry(e.clip.id) }
                            Spacer(Modifier.width(4.dp))
                            SmallBtn("DELETE", C.Danger) { store.purgeTrashEntry(e.clip.id) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                item {
                    PGhostButton("EMPTY TRASH", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { store.emptyTrash() }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
fun TimelineScreen(store: ClipStore, onBack: () -> Unit) {
    LaunchedEffect(Unit) { store.awardEgg("timeline_open") }
    val rev = store.rev
    val all = store.clips.filter { !it.hidden || store.hiddenUnlocked }.sortedByDescending { it.createdAt }
    val dayFmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val todayKey = dayFmt.format(Date())
    val yestKey = dayFmt.format(Date(System.currentTimeMillis() - 86400_000L))
    val groups = all.groupBy { dayFmt.format(Date(it.createdAt)) }.toList()
    val timeFmt = java.text.SimpleDateFormat("HH:mm", Locale.US)
    val labelFmt = java.text.SimpleDateFormat("EEE d MMM", Locale.US)
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("TIMELINE", onBack = onBack, right = "${all.size} CLIP(S)")
        Text("Your copied clips in time order, newest first. Hidden clips stay out until the hidden PIN is open.", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
        if (all.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                VaultIcon(54)
                Spacer(Modifier.height(8.dp))
                Text("NOTHING ON THE TIMELINE", color = C.Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Copy something to start the history", color = C.Muted, fontSize = 11.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                for ((key, list) in groups) {
                    item {
                        val label = when (key) {
                            todayKey -> "TODAY"
                            yestKey -> "YESTERDAY"
                            else -> labelFmt.format(Date(list.first().createdAt)).uppercase(Locale.US)
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(C.Mint))
                            Spacer(Modifier.width(6.dp))
                            Text(label, color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Spacer(Modifier.weight(1f))
                            Text("${list.size} clip(s)", color = C.Dim, fontSize = 10.sp)
                        }
                    }
                    items(list, key = { it.id }) { c ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(timeFmt.format(Date(c.createdAt)), color = C.Dim, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
                            Box(Modifier.width(2.dp).height(34.dp).background(C.Border))
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(3.dp)).background(C.Card)
                                    .border(1.dp, C.Border, RoundedCornerShape(3.dp)).padding(9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (c.imagePath != null) ClipThumb(store, c.imagePath!!, 28) else TypeBadge(c.type, 28)
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(if (c.isMaskedNow()) "••••••••" else c.displayName(), color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(c.category + " · " + (if (c.tags.isNotEmpty()) "#" + c.tags.joinToString(" #") else "no tags"), color = C.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AutoTagScreen(store: ClipStore, onBack: () -> Unit) {
    val rev = store.rev
    var keyword by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader("AUTO-TAG RULES", onBack = onBack, right = "${store.autoTags.size} RULE(S)")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            KCard(accent = C.Lime) {
                SectionTitle("NEW RULE", color = C.Lime)
                Text("When a new clip contains the keyword, Clip Vault adds the tag by itself. Example: keyword 'http' adds the tag 'web'.", color = C.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                KField(keyword, { keyword = it }, "Keyword", "Keyword field")
                Spacer(Modifier.height(6.dp))
                KField(tag, { tag = it }, "Tag to add", "Tag field")
                Spacer(Modifier.height(8.dp))
                PButton("ADD RULE", modifier = Modifier.fillMaxWidth()) {
                    if (store.addAutoTag(keyword, tag)) {
                        keyword = ""
                        tag = ""
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionTitle("ACTIVE RULES", right = "AUTO ON COPY", color = C.Lime)
            if (store.autoTags.isEmpty()) {
                KCard { Text("No auto-tag rules yet. Add one above and new clips get the tag automatically.", color = C.Muted, fontSize = 12.sp) }
            } else {
                for ((i, r) in store.autoTags.toList().withIndex()) {
                    KCard(accent = C.Lime) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("\"${r.keyword}\" -> #${r.tag}", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("New clips containing \"${r.keyword}\" get the tag ${r.tag}", color = C.Muted, fontSize = 10.sp)
                            }
                            Spacer(Modifier.width(6.dp))
                            SmallBtn("REMOVE", C.Danger) { store.removeAutoTag(i) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            Text("Rules run on new clips only - old clips keep their tags.", color = C.Dim, fontSize = 10.sp)
        }
    }
}

@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val store = runCatching { ClipStore.get(LocalContext.current) }.getOrNull()
    val scale = remember { Animatable(0.72f) }
    val alpha = remember { Animatable(0f) }
    val door = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        alpha.animateTo(1f, androidx.compose.animation.core.tween(280))
        scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 260f))
        door.animateTo(1f, androidx.compose.animation.core.tween(520))
        delay(620)
        onDone()
    }
    Box(
        Modifier.fillMaxSize().background(C.Bg)
            .clickable {
                if (store != null) {
                    val n = store.incCounter("splash_tap")
                    if (n >= 5) store.awardEgg("splash_tap_5")
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value; this.alpha = alpha.value },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VaultIcon(120, glow = true)
            Spacer(Modifier.height(14.dp))
            Text("CLIP VAULT", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 32.sp, letterSpacing = 3.sp)
            Spacer(Modifier.height(4.dp))
            Text("[ SYSTEM LOADING… ]", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(10.dp))
            Text("ARISE.", color = C.Mint.copy(alpha = door.value * 0.5f), fontSize = 10.sp, letterSpacing = 4.sp)
        }
    }
}


fun shareFile(ctx: android.content.Context, store: ClipStore, path: String, mime: String, title: String) {
    try {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(path))
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {
        store.lastMsg = "Couldn't share"
    }
}

fun shareCategoryClips(ctx: android.content.Context, store: ClipStore, list: List<Clip>) {
    val texts = list.filter { it.imagePath == null && it.text.isNotBlank() }.map { it.text }
    if (texts.isEmpty()) {
        store.lastMsg = "Nothing to share"
        return
    }
    try {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, texts.joinToString("\n\n"))
        }
        ctx.startActivity(Intent.createChooser(i, "Share category").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        store.lastMsg = "Sharing ${texts.size} clip(s)"
    } catch (_: Throwable) {
        store.lastMsg = "Couldn't share"
    }
}


fun isAccessibilityOn(ctx: android.content.Context): Boolean {
    return try {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        enabled.split(':').any { it.startsWith(ctx.packageName + "/", ignoreCase = true) }
    } catch (_: Throwable) {
        false
    }
}
