package com.ace.clipvault

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

sealed interface Route {
    data object QuickNote : Route
    data class Detail(val id: String) : Route
    data object Backup : Route
    data object ChangePin : Route
    data object HiddenPin : Route
    data object EggsLog : Route
    data object Stats : Route
    data object Duplicates : Route
    data object Trash : Route
    data object Timeline : Route
    data object AutoTag : Route
    data object Snippets : Route
}

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableStateOf(0)
    private lateinit var store: ClipStore
    private var resumed = false
    private val lockHandler = Handler(Looper.getMainLooper())
    private val lockRunnable = Runnable { if (!resumed && store.hasVault) store.lock() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        store = ClipStore.get(applicationContext)
        askNotificationPermission()
        setContent { Root(store, resumeTick) }
        handleIntent(intent)
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type ?: ""
                if (type.startsWith("image/")) {
                    val uri = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                    if (uri != null) store.pendingImageUri = uri
                } else {
                    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    if (!text.isNullOrBlank()) store.pendingText = text
                }
                intent.action = null
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val type = intent.type ?: ""
                if (type.startsWith("image/")) {
                    val uris = intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                    if (uris != null && uris.isNotEmpty()) store.pendingImageUris = uris
                }
                intent.action = null
            }
            "com.ace.clipvault.ACTION_SAVE_CLIP" -> {
                store.pendingCaptureNow = true
                intent.action = null
            }
            "com.ace.clipvault.ACTION_QUICK_NOTE" -> {
                store.pendingQuickNote = true
                intent.action = null
            }
        }
        if (intent.getBooleanExtra("capture_now", false)) {
            store.pendingCaptureNow = true
            intent.removeExtra("capture_now")
        }
        val openClip = intent.getStringExtra("open_clip")
        if (!openClip.isNullOrBlank()) {
            store.pendingOpenClipId = openClip
            intent.removeExtra("open_clip")
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        store.lastTouchAt = System.currentTimeMillis()
        lockHandler.removeCallbacks(lockRunnable)
        resumeTick += 1
        store.checkDateEggs()
        if (store.hasVault && store.watchOn) WatcherCtl.start(this)
        window.decorView.postDelayed({
            if (store.hasVault && store.watchOn) store.captureClipboard("Open")
        }, 600)
    }

    override fun onStop() {
        super.onStop()
        resumed = false
        if (store.hasVault && store.lockOnLeave) {
            val delay = store.lockDelaySec
            if (delay <= 0) {
                store.lock()
            } else {
                lockHandler.removeCallbacks(lockRunnable)
                lockHandler.postDelayed(lockRunnable, delay * 1000L)
            }
        }
    }
}

@Composable
fun Root(store: ClipStore, resumeTick: Int) {
    val ctx = LocalContext.current
    var splash by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        when {
            !store.hasVault || store.setupPaused -> SetupFlow(store) {
                store.setupPaused = false
                WatcherCtl.sync(ctx)
                store.lastMsg = "[SYSTEM] Vault created"
            }
            !store.unlocked -> LockScreen(store)
            else -> Shell(store, resumeTick)
        }
    }
    AnimatedVisibility(
        visible = splash,
        exit = fadeOut(tween(340))
    ) {
        SplashOverlay { splash = false }
    }
}

@Composable
fun Shell(store: ClipStore, resumeTick: Int) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var stack by remember { mutableStateOf(listOf<Route>()) }
    val visitedTabs = remember { mutableSetOf<Int>() }
    var eggVisible by remember { mutableStateOf(false) }
    val current = stack.lastOrNull()

    fun push(r: Route) { stack = stack + r }
    fun pop() {
        if (stack.isNotEmpty()) {
            stack = stack.dropLast(1)
            val n = store.incCounter("back")
            if (n >= 5) store.awardEgg("back_5")
        }
    }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    LaunchedEffect(tab) {
        visitedTabs.add(tab)
        if (visitedTabs.size >= 4) store.awardEgg("tabs_all")
    }

    LaunchedEffect(store.lastMsg) {
        val m = store.lastMsg
        if (m.isNotEmpty()) {
            delay(6500)
            if (store.lastMsg == m) store.lastMsg = ""
        }
    }

    LaunchedEffect(store.eggFxTick) {
        if (store.eggFxTick > 0) {
            eggVisible = true
            delay(2500)
            eggVisible = false
        }
    }

    // Idle auto-lock: locks the vault when the screen sits open with no taps
    LaunchedEffect(store.idleLockMin) {
        while (store.idleLockMin > 0) {
            delay(10_000)
            if (store.unlocked && System.currentTimeMillis() - store.lastTouchAt >= store.idleLockMin * 60_000L) {
                store.lock()
                break
            }
        }
    }

    // Pending share / shortcut work, handled once unlocked
    LaunchedEffect(resumeTick, store.unlocked, store.pendingText, store.pendingImageUri, store.pendingImageUris, store.pendingQuickNote, store.pendingCaptureNow, store.pendingOpenClipId) {
        if (!store.unlocked) return@LaunchedEffect
        val openId = store.pendingOpenClipId
        if (openId != null) {
            store.pendingOpenClipId = null
            if (store.find(openId) != null) stack = stack + Route.Detail(openId)
        }
        val txt = store.pendingText
        if (txt != null) {
            store.pendingText = null
            val c = store.captureFromShare(txt)
            if (c != null) store.lastMsg = "[QUEST: NEW CLIP SAVED]"
        }
        val uri = store.pendingImageUri
        if (uri != null) {
            store.pendingImageUri = null
            val c = store.captureFromShareUri(uri)
            if (c != null) store.lastMsg = "[QUEST: NEW CLIP SAVED]"
        }
        val uris = store.pendingImageUris
        if (uris.isNotEmpty()) {
            store.pendingImageUris = emptyList()
            var saved = 0
            for (u in uris) {
                if (store.captureFromShareUri(u) != null) saved += 1
            }
            if (saved > 0) store.lastMsg = "[QUEST: $saved IMAGE(S) SAVED]"
        }
        if (store.pendingQuickNote) {
            store.pendingQuickNote = false
            stack = stack + Route.QuickNote
        }
        if (store.pendingCaptureNow) {
            store.pendingCaptureNow = false
            if (store.captureClipboard("Open")) store.lastMsg = "[QUEST: NEW CLIP SAVED]"
            else store.lastMsg = "Clipboard is empty"
        }
    }

    Box(
        Modifier.fillMaxSize().systemBarsPadding().imePadding()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        store.lastTouchAt = System.currentTimeMillis()
                    }
                }
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (current == null) {
                    when (tab) {
                        0 -> ClipListScreen(store, onOpen = { push(Route.Detail(it)) }, onQuickNote = { push(Route.QuickNote) }, onBackup = { push(Route.Backup) })
                        1 -> CategoriesScreen(store)
                        2 -> ActivityScreen(store)
                        else -> MoreScreen(store) { push(it) }
                    }
                } else {
                    when (current) {
                        is Route.Detail -> DetailScreen(store, current.id, onBack = { pop() })
                        is Route.QuickNote -> QuickNoteScreen(store, onBack = { pop() })
                        is Route.Backup -> BackupScreen(store, onBack = { pop() })
                        is Route.ChangePin -> ChangePinScreen(store, onBack = { pop() })
                        is Route.HiddenPin -> HiddenPinScreen(store, onBack = { pop() })
                        is Route.EggsLog -> EggsLogScreen(store, onBack = { pop() })
                        is Route.Stats -> StatsScreen(store, onBack = { pop() })
                        is Route.Duplicates -> DuplicatesScreen(store, onBack = { pop() })
                        is Route.Trash -> TrashScreen(store, onBack = { pop() })
                        is Route.Timeline -> TimelineScreen(store, onBack = { pop() })
                        is Route.AutoTag -> AutoTagScreen(store, onBack = { pop() })
                        is Route.Snippets -> SnippetsScreen(store, onBack = { pop() })
                        else -> {}
                    }
                }
            }
            if (stack.isEmpty()) BottomNav(tab) { tab = it }
        }

        // undo bar (12 s)
        if (store.undoIds.isNotEmpty()) {
            LaunchedEffect(store.undoSeq) {
                delay(12000)
                store.clearUndo()
            }
            Box(
                Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = if (stack.isEmpty()) 80.dp else 14.dp)
                    .clip(RoundedCornerShape(4.dp)).background(C.Card2)
                    .border(1.dp, C.Gold, RoundedCornerShape(4.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Clip moved to trash", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    SmallBtn("UNDO", C.Gold) { store.undoLastDelete() }
                }
            }
        }

        // toast banner
        AnimatedVisibility(
            visible = store.lastMsg.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = if (store.undoIds.isNotEmpty()) 128.dp else 86.dp),
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 2 }
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(4.dp)).background(C.Card2)
                    .border(1.dp, C.Mint, RoundedCornerShape(4.dp)).padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(store.lastMsg, color = C.Mint, fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }

        // egg found overlay
        AnimatedVisibility(
            visible = eggVisible,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(180)) + scaleIn(tween(260), initialScale = 0.7f),
            exit = fadeOut(tween(280))
        ) {
            Box(
                Modifier.padding(24.dp).clip(RoundedCornerShape(4.dp)).background(C.Card)
                    .border(1.5.dp, C.Gold, RoundedCornerShape(4.dp)).padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("\uD83E\uDD5A EGG FOUND", color = C.Gold, fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 1.2.sp)
                    Spacer(Modifier.padding(2.dp))
                    Text(store.eggFxTitle, color = C.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.padding(2.dp))
                    Text(store.eggFxSub, color = C.Mint, fontSize = 12.sp, textAlign = TextAlign.Center)
                    Text("${store.eggsFound.size}/${Eggs.total()} eggs found", color = C.Muted, fontSize = 10.sp)
                }
            }
        }

        ConfettiOverlay(store.confettiTick)
    }
}
