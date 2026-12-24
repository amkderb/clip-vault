package com.ace.clipvault

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private val TITLE_MILESTONES = setOf(3, 5, 7, 10, 13, 15, 21, 28, 33, 50, 100)
private val QUERY_EGGS = mapOf(
    "pally" to "q_pally", "ace" to "q_ace", "egg" to "q_egg", "vault" to "q_vault",
    "konami" to "q_konami", "42" to "q_42", "hello" to "q_hello", "banana" to "q_banana",
    "pizza" to "q_pizza", "giza" to "q_giza", "egypt" to "q_egypt", "2012" to "q_2012",
    "august" to "q_august", "school" to "q_school", "homework" to "q_homework", "code" to "q_code",
    "password" to "q_password", "secret" to "q_secret", "dance" to "q_dance", "universe" to "q_universe",
    "arise" to "q_arise", "shadow" to "q_shadow", "goal" to "q_goal", "pingpong" to "q_pingpong",
    "monarch" to "q_monarch", "striker" to "q_striker"
)
private val DATE_LABELS = listOf("ANY", "TODAY", "7 DAYS", "30 DAYS", "CUSTOM")

fun pickDate(ctx: android.content.Context, initial: Long?, onPick: (Long) -> Unit) {
    try {
        val cal = java.util.Calendar.getInstance()
        if (initial != null) cal.timeInMillis = initial
        val dlg = android.app.DatePickerDialog(ctx, { _, y, m, d ->
            val c = java.util.Calendar.getInstance()
            c.set(y, m, d, 0, 0, 0)
            c.set(java.util.Calendar.MILLISECOND, 0)
            onPick(c.timeInMillis)
        }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH))
        dlg.show()
    } catch (_: Throwable) {
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClipListScreen(store: ClipStore, onOpen: (String) -> Unit, onQuickNote: () -> Unit, onBackup: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rev = store.rev
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ALL") }
    var dateFilter by remember { mutableStateOf(0) }
    var dateFrom by remember { mutableStateOf<Long?>(null) }
    var dateTo by remember { mutableStateOf<Long?>(null) }
    val seenFilters = remember { mutableSetOf<String>() }
    val titleBounce = remember { Animatable(1f) }
    val logoBounce = remember { Animatable(1f) }
    val fabPulse = remember { Animatable(1f) }
    var selMode by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf(setOf<String>()) }
    var confirmBulkDel by remember { mutableStateOf(false) }
    var moveOpen by remember { mutableStateOf(false) }
    var tagOpen by remember { mutableStateOf(false) }
    var tagText by remember { mutableStateOf("") }
    var askHidden by remember { mutableStateOf(false) }
    var hiddenPin by remember { mutableStateOf("") }
    var hiddenErr by remember { mutableStateOf("") }
    var folderOpen by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }

    // visible clips
    val dayCal = java.util.Calendar.getInstance()
    dayCal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    dayCal.set(java.util.Calendar.MINUTE, 0)
    dayCal.set(java.util.Calendar.SECOND, 0)
    dayCal.set(java.util.Calendar.MILLISECOND, 0)
    val todayStart = dayCal.timeInMillis
    val visible = store.clips.filter { c ->
        val inDate = when (dateFilter) {
            1 -> c.createdAt >= todayStart
            2 -> c.createdAt >= todayStart - 6 * 86400_000L
            3 -> c.createdAt >= todayStart - 29 * 86400_000L
            4 -> (dateFrom == null || c.createdAt >= dateFrom!!) && (dateTo == null || c.createdAt <= dateTo!!)
            else -> true
        }
        if (!inDate) return@filter false
        when {
            c.hidden && !store.hiddenUnlocked -> false
            filter == "HIDDEN" -> c.hidden
            filter == "★ FAV" -> c.favorite
            filter == "PINNED" -> c.pinned
            filter == "ALL" -> true
            else -> c.category == filter
        }
    }
    val q = query.trim().lowercase()
    val filtered = visible.filter { c ->
        q.isEmpty() || c.displayName().lowercase().contains(q) || c.text.lowercase().contains(q) ||
            c.tags.any { it.lowercase().contains(q) } || c.category.lowercase().contains(q)
    }
    val sorted = when (store.sortMode) {
        1 -> filtered.sortedWith(compareBy<Clip> { !it.pinned }.thenBy { it.createdAt })
        2 -> filtered.sortedWith(compareBy<Clip> { !it.pinned }.thenBy { it.displayName().lowercase() })
        3 -> filtered.sortedWith(compareBy<Clip> { !it.pinned }.thenByDescending { it.useCount }.thenByDescending { it.createdAt })
        else -> filtered.sortedWith(compareBy<Clip> { !it.pinned }.thenByDescending { it.createdAt })
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        // Header with tappable logo + title
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.graphicsLayer { scaleX = logoBounce.value; scaleY = logoBounce.value }
                    .combinedClickable(
                        onClick = {
                            val n = store.incCounter("logo_tap")
                            scope.launch { logoBounce.snapTo(0.86f); logoBounce.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f)) }
                            if (n in TITLE_MILESTONES) store.awardEgg("logo_$n")
                        },
                        onLongClick = { store.awardEgg("logo_long") }
                    )
            ) {
                VaultIcon(44, glow = true)
            }
            Spacer(Modifier.width(10.dp))
            Column(
                Modifier.weight(1f).graphicsLayer { scaleX = titleBounce.value; scaleY = titleBounce.value }
                    .combinedClickable(
                        onClick = {
                            val n = store.incCounter("title_tap")
                            scope.launch { titleBounce.snapTo(0.9f); titleBounce.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 520f)) }
                            if (n in TITLE_MILESTONES) store.awardEgg("title_$n")
                        },
                        onLongClick = { store.awardEgg("title_long") }
                    )
            ) {
                Text("CLIP VAULT", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 23.sp, letterSpacing = 1.5.sp)
                Text("[SYSTEM] ${store.clips.size} CLIPS SECURED", color = C.Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            }
            Box(
                Modifier.clip(RoundedCornerShape(3.dp)).background(C.Card2)
                    .border(1.dp, C.Mint.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                    .clickScale { onQuickNote() }.padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text("NOTE", color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            }
        }

        if (selMode) {
            // selection panel
            KCard(accent = C.Gold) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("SELECT MODE", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.2.sp)
                        Text("${sel.size} SELECTED", color = C.Text, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    }
                    SmallBtn("ALL", C.Mint) {
                        sel = sorted.map { it.id }.toSet()
                        if (sel.size >= 3) store.awardEgg("sel_3")
                    }
                    Spacer(Modifier.width(6.dp))
                    SmallBtn("CANCEL", C.Muted) {
                        selMode = false
                        sel = emptySet()
                        confirmBulkDel = false
                        moveOpen = false
                        tagOpen = false
                        tagText = ""
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("★ FAV", false, C.Gold) { store.favoriteMany(sel.toList(), true) }
                    PChip("PIN", false, C.Gold) { store.pinMany(sel.toList(), true) }
                    PChip("HIDE", false, C.Pink) { store.hideMany(sel.toList(), true) }
                    PChip("SHARE", false, C.Mint) {
                        shareManyClips(ctx, store, sorted.filter { it.id in sel })
                        selMode = false
                        sel = emptySet()
                    }
                    PChip("MERGE", false, C.Violet) {
                        val merged = store.mergeMany(sorted.filter { it.id in sel }.map { it.id })
                        if (merged != null) {
                            selMode = false
                            sel = emptySet()
                        }
                    }
                    PChip("MOVE", false, C.Cyan) { moveOpen = !moveOpen }
                    PChip("TAG", false, C.Lime) { tagOpen = !tagOpen }
                    PChip("DELETE", false, C.Danger) { confirmBulkDel = true }
                }
                if (moveOpen) {
                    Spacer(Modifier.height(6.dp))
                    Text("MOVE TO CATEGORY", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        for (cn in store.allCategoryNames()) {
                            PChip(cn, false, CatColors.colorOf(cn, store.customCats)) {
                                store.moveMany(sel.toList(), cn)
                                moveOpen = false
                            }
                        }
                    }
                }
                if (tagOpen) {
                    Spacer(Modifier.height(6.dp))
                    Text("TAG SELECTED CLIPS", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    KField(tagText, { tagText = it }, "Tag name", "Bulk tag field")
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("ADD TAG", modifier = Modifier.weight(1f)) { store.tagMany(sel.toList(), tagText, true) }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("REMOVE TAG", modifier = Modifier.weight(1f), fg = C.Danger) { store.tagMany(sel.toList(), tagText, false) }
                    }
                }
                if (confirmBulkDel) {
                    Spacer(Modifier.height(8.dp))
                    Text("DELETE ${sel.size} CLIP(S)?", color = C.Danger, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("YES, DELETE", modifier = Modifier.weight(1f), bg = C.Danger, fg = C.Text) {
                            store.deleteMany(sel.toList())
                            selMode = false
                            sel = emptySet()
                            confirmBulkDel = false
                            tagOpen = false
                            tagText = ""
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { confirmBulkDel = false }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        } else {
            // Daily hint card
            val daily = Eggs.daily(store.eggsFound.keys)
            KCard(
                accent = C.Violet,
                modifier = Modifier.combinedClickable(
                    onClick = { store.awardEgg("hint_tap") },
                    onLongClick = { store.awardEgg("lp_hint") }
                )
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("EGG OF THE DAY", color = C.Violet, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.2.sp)
                        Spacer(Modifier.height(3.dp))
                        if (daily != null) {
                            Text("HINT: ${daily.hint}", color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("All ${Eggs.total()} eggs found. You broke the System.", color = C.Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${store.eggsFound.size}/${Eggs.total()}", color = C.Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))

            // Backup reminder (set interval)
            if (store.backupReminderOn && store.clips.isNotEmpty()) {
                val last = store.lastBackupAt
                val ageDays = if (last <= 0L) -1L else (System.currentTimeMillis() - last) / 86400_000L
                if (last <= 0L || ageDays >= store.backupDays.toLong()) {
                    KCard(accent = C.Orange) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("BACKUP REMINDER", color = C.Orange, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.2.sp)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    if (last <= 0L) "No encrypted backup yet - ${store.clips.size} clip(s) in the vault"
                                    else "Last backup ${ageDays} day(s) ago - time for a fresh one",
                                    color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            SmallBtn("BACKUP", C.Orange) { onBackup() }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            // Search + clear
            Row(verticalAlignment = Alignment.CenterVertically) {
                KField(query, { v ->
                    query = v
                    val lv = v.trim().lowercase()
                    QUERY_EGGS[lv]?.let { store.awardEgg(it) }
                    if (lv.length >= 4 && store.clips.none { it.displayName().lowercase().contains(lv) || it.text.lowercase().contains(lv) }) {
                        store.awardEgg("search_empty")
                    }
                }, "Search clips", "Search clips", modifier = Modifier.weight(1f), onIme = { if (query.isNotBlank()) store.addSearch(query) })
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    PGhostButton("CLEAR", onClick = {
                        if (query.isNotBlank()) store.addSearch(query)
                        query = ""
                    })
                    Spacer(Modifier.width(4.dp))
                    PGhostButton("SAVE", fg = C.Gold, onClick = { store.addSavedFilter(query) })
                } else {
                    Spacer(Modifier.width(4.dp))
                    PGhostButton("＋ FOLDER", fg = C.Gold, onClick = { folderOpen = !folderOpen })
                }
            }
            Spacer(Modifier.height(6.dp))

            if (folderOpen) {
                KCard(accent = C.Gold) {
                    SectionTitle("SMART FOLDER", right = "SAVES THE VIEW", color = C.Gold)
                    KField(folderName, { folderName = it }, "Smart folder name", "Smart folder name field")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Saves: " + buildString {
                            if (query.isNotBlank()) append("search \"$query\" ")
                            if (filter != "ALL") append("filter $filter ")
                            if (dateFilter != 0) append("date ${DATE_LABELS[dateFilter]} ")
                            if (isEmpty()) append("the whole vault")
                        },
                        color = C.Muted, fontSize = 11.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("SAVE FOLDER", modifier = Modifier.weight(1f)) {
                            if (store.addSmartFolder(folderName, query, filter, dateFilter)) {
                                folderName = ""
                                folderOpen = false
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { folderOpen = false; folderName = "" }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (query.isBlank() && store.smartFolders.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    Text("FOLDERS", color = C.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(end = 8.dp))
                    for (f in store.smartFolders) {
                        PChip("\u25B8 " + f.name, false, C.Cyan) {
                            query = f.query
                            filter = f.filter
                            dateFilter = f.dateFilter.coerceIn(0, DATE_LABELS.size - 1)
                            store.lastMsg = "Smart folder: " + f.name
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            // Recent searches + saved searches
            if (query.isBlank() && (store.searchHistory.isNotEmpty() || store.lastClearedSearches.isNotEmpty() || store.savedFilters.isNotEmpty())) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    if (store.searchHistory.isNotEmpty() || store.lastClearedSearches.isNotEmpty()) {
                        Text("RECENT", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(end = 8.dp))
                        for (h in store.searchHistory) {
                            PChip(h, false, C.Cyan) {
                                query = h
                                store.addSearch(h)
                            }
                        }
                        if (store.searchHistory.isNotEmpty()) {
                            PChip("CLEAR RECENT", false, C.Danger) { store.clearSearchHistory() }
                        }
                        if (store.searchHistory.isEmpty() && store.lastClearedSearches.isNotEmpty()) {
                            PChip("UNDO CLEAR", false, C.Gold) { store.restoreSearchHistory() }
                        }
                    }
                    if (store.savedFilters.isNotEmpty()) {
                        Text("SAVED", color = C.Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(start = 6.dp, end = 8.dp))
                        for (s in store.savedFilters) {
                            PChip(s, false, C.Gold) { query = s }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            // Sort + filter chips
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                PChip("SORT: ${store.sortLabel()}", false, C.Gold) { store.cycleSort() }
                PChip("DATE: ${DATE_LABELS[dateFilter]}", dateFilter != 0, C.Cyan) { dateFilter = (dateFilter + 1) % DATE_LABELS.size }
                val chips = mutableListOf("ALL", "★ FAV", "PINNED")
                for (b in BUILTIN_CATS) chips.add(b.second)
                for (cc in store.customCats) chips.add(cc.name)
                if (store.hiddenUnlocked || store.clips.any { it.hidden }) chips.add("HIDDEN")
                for (name in chips) {
                    val col = when (name) {
                        "ALL" -> C.Mint
                        "★ FAV", "PINNED" -> C.Gold
                        "HIDDEN" -> C.Violet
                        else -> store.allCategoryNames().firstOrNull { builtinLabel(it) == name || it == name }?.let { CatColors.colorOf(it, store.customCats) } ?: C.Mint
                    }
                    PChip(name, filter == name, col) {
                        if (name == "HIDDEN" && !store.hiddenUnlocked) {
                            if (store.hasHiddenPin()) {
                                hiddenPin = ""
                                hiddenErr = ""
                                askHidden = true
                            } else {
                                store.lastMsg = "Set a hidden PIN in Settings - HIDDEN PIN"
                            }
                        } else {
                            filter = name
                        }
                        seenFilters.add(name)
                        if (seenFilters.size >= 4) store.awardEgg("filter_4")
                    }
                }
            }
            if (dateFilter == 4) {
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SmallBtn("FROM: " + (dateFrom?.let { ClipUtil.shortDate(it) } ?: "SET"), C.Cyan) {
                        pickDate(ctx, dateFrom) { ts ->
                            dateFrom = ts
                            store.awardEgg("date_custom")
                            store.lastMsg = "Date range: from " + ClipUtil.shortDate(ts)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    SmallBtn("TO: " + (dateTo?.let { ClipUtil.shortDate(it) } ?: "SET"), C.Cyan) {
                        pickDate(ctx, dateTo) { ts ->
                            dateTo = ts + 86_399_999L
                            store.awardEgg("date_custom")
                            store.lastMsg = "Date range: to " + ClipUtil.shortDate(ts)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    SmallBtn("RESET", C.Muted) { dateFrom = null; dateTo = null }
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (sorted.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(top = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.combinedClickable(
                            onClick = {
                                val n = store.incCounter("empty_tap")
                                if (n >= 5) store.awardEgg("empty_tap_5")
                            },
                            onLongClick = { store.awardEgg("lp_empty") }
                        ).padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            VaultIcon(64)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (query.isNotBlank() || filter != "ALL") "NO CLIPS IN THIS VIEW" else "NO CLIPS YET",
                                color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (query.isNotBlank() || filter != "ALL") "Try ALL or clear the search" else "Nothing copied yet. Copy something and it lands here, or tap ＋ PASTE",
                                color = C.Muted, fontSize = 12.sp
                            )
                        }
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 90.dp)) {
                    itemsIndexed(sorted, key = { _, c -> c.id }) { index, clip ->
                        AnimatedClipCard(index, clip.id) {
                            ClipCard(
                                clip, store, index,
                                selectMode = selMode,
                                selected = clip.id in sel,
                                onOpen = {
                                    if (query.isNotBlank()) store.addSearch(query)
                                    val n = store.incCounter("open_" + clip.id)
                                    if (n == 3) store.awardEgg("open_3")
                                    if (n == 5) store.awardEgg("open_5")
                                    onOpen(clip.id)
                                },
                                onLongPress = {
                                    if (!selMode) {
                                        selMode = true
                                        sel = setOf(clip.id)
                                        confirmBulkDel = false
                                        moveOpen = false
                                    } else {
                                        val next = if (clip.id in sel) sel - clip.id else sel + clip.id
                                        sel = next
                                        if (next.size >= 3) store.awardEgg("sel_3")
                                        if (next.isEmpty()) selMode = false
                                    }
                                },
                                onToggleSelect = {
                                    val next = if (clip.id in sel) sel - clip.id else sel + clip.id
                                    sel = next
                                    if (next.size >= 3) store.awardEgg("sel_3")
                                    if (next.isEmpty()) selMode = false
                                }
                            )
                        }
                    }
                }
            }

            // FAB
            if (!selMode) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(bottom = 14.dp, end = 4.dp)
                        .graphicsLayer { scaleX = fabPulse.value; scaleY = fabPulse.value }
                        .clip(RoundedCornerShape(6.dp))
                        .background(Brush.horizontalGradient(listOf(C.Emerald, C.Mint)))
                        .border(1.dp, C.Glow, RoundedCornerShape(6.dp))
                        .combinedClickable(
                            onClick = {
                                scope.launch { fabPulse.snapTo(0.88f); fabPulse.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 600f)) }
                                if (store.captureClipboard()) store.lastMsg = "[SYSTEM] Clipboard saved"
                                else store.lastMsg = "Clipboard is empty"
                            },
                            onLongClick = { store.awardEgg("lp_fab") }
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Text("＋ PASTE", color = C.Ink, fontWeight = FontWeight.Black, fontSize = 14.sp, letterSpacing = 0.8.sp)
                }
            }
        }
    }

    // Hidden PIN prompt (when tapping the HIDDEN chip while locked)
    if (askHidden) {
        Box(
            Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.97f)).clickable { }.padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            KCard(accent = C.Violet) {
                Text("HIDDEN CLIPS", color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Spacer(Modifier.height(4.dp))
                Text("Enter the hidden PIN to reveal your hidden clips", color = C.Muted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                PinDots(hiddenPin.length)
                if (hiddenErr.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(hiddenErr, color = C.Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                PinPad(
                    onDigit = { ch ->
                        if (hiddenPin.length < 6) {
                            hiddenPin += ch
                            hiddenErr = ""
                            if (hiddenPin.length == 6) {
                                if (store.tryHiddenPin(hiddenPin)) {
                                    store.awardEgg("hidden_chip")
                                    filter = "HIDDEN"
                                    askHidden = false
                                    hiddenPin = ""
                                } else {
                                    hiddenErr = "Wrong hidden PIN - try again"
                                    hiddenPin = ""
                                }
                            }
                        }
                    },
                    onBack = { if (hiddenPin.isNotEmpty()) hiddenPin = hiddenPin.dropLast(1) }
                )
                Spacer(Modifier.height(8.dp))
                PGhostButton("CANCEL", modifier = Modifier.fillMaxWidth()) {
                    askHidden = false
                    hiddenPin = ""
                    hiddenErr = ""
                }
            }
        }
    }
    }
}

@Composable
fun ClipThumb(store: ClipStore, name: String, size: Int = 36) {
    val bmp = remember(name) {
        try {
            val o = BitmapFactory.Options().apply { inSampleSize = 8 }
            BitmapFactory.decodeFile(File(store.imageDir, name).absolutePath, o)
        } catch (_: Throwable) {
            null
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Clip image thumbnail",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size.dp).clip(RoundedCornerShape(3.dp)).border(1.dp, C.Border, RoundedCornerShape(3.dp))
        )
    } else {
        TypeBadge(ClipType.IMAGE, size)
    }
}

@Composable
fun AnimatedClipCard(index: Int, key: Any, content: @Composable () -> Unit) {
    var shown by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        delay((index.coerceAtMost(8)) * 45L)
        shown = true
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "a")
    val offset by androidx.compose.animation.core.animateFloatAsState(if (shown) 0f else 60f, spring(dampingRatio = 0.8f, stiffness = 380f), label = "o")
    Box(Modifier.graphicsLayer { this.alpha = alpha; translationY = offset }) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClipCard(
    clip: Clip,
    store: ClipStore,
    index: Int,
    selectMode: Boolean = false,
    selected: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit = {},
    onToggleSelect: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val starBounce = remember { Animatable(1f) }
    val isFresh = store.freshId == clip.id
    val compact = store.compactCards
    val ts = store.textScale()
    val bg by animateColorAsState(
        targetValue = if (isFresh) C.Mint.copy(alpha = 0.16f) else C.Card.copy(alpha = 0.92f),
        animationSpec = tween(600),
        label = "cardBg"
    )
    val borderCol = when {
        selected -> C.Mint
        isFresh -> C.Mint
        clip.pinned -> C.Gold
        else -> C.Border
    }
    LaunchedEffect(isFresh) {
        if (isFresh) {
            delay(3600)
            if (store.freshId == clip.id) store.freshId = null
        }
    }
    val catColor = CatColors.colorOf(clip.category, store.customCats)
    val rank = CatColors.rankOf(clip.category, store.customCats)
    Column(
        Modifier.fillMaxWidth().padding(bottom = if (compact) 5.dp else 8.dp).clip(RoundedCornerShape(4.dp)).background(bg)
            .border(if (selected) 2.dp else 1.dp, borderCol, RoundedCornerShape(4.dp))
            .combinedClickable(
                onClick = { if (selectMode) onToggleSelect() else onOpen() },
                onLongClick = { onLongPress() }
            ).padding(if (compact) 8.dp else 11.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (selectMode) {
                Box(
                    Modifier.size(22.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (selected) C.Mint else C.Card2)
                        .border(1.dp, if (selected) C.Mint else C.Border, RoundedCornerShape(3.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (selected) "\u2713" else "", color = C.Ink, fontWeight = FontWeight.Black, fontSize = 13.sp)
                }
                Spacer(Modifier.width(8.dp))
            }
            if (clip.imagePath != null) ClipThumb(store, clip.imagePath!!, 36) else TypeBadge(clip.type, 36)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (clip.isMaskedNow()) "\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022" else clip.displayName(),
                    color = C.Text, fontSize = ((if (compact) 13f else 14f) * ts).sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (!compact) {
                    if (clip.isMaskedNow()) {
                        Text("Sensitive clip · tap to reveal", color = C.Muted, fontSize = (12f * ts).sp, maxLines = 1)
                    } else {
                        val preview = if (clip.imagePath != null) "Image clip" else clip.preview()
                        if (preview.isNotBlank() && preview != clip.displayName()) {
                            Text(preview, color = C.Muted, fontSize = (12f * ts).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (!selectMode) {
                Box(
                    Modifier.graphicsLayer { scaleX = starBounce.value; scaleY = starBounce.value }
                        .combinedClickable(
                            onClick = {
                                store.toggleFavorite(clip.id)
                                scope.launch { starBounce.snapTo(1.45f); starBounce.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f)) }
                            },
                            onLongClick = { store.awardEgg("lp_star") }
                        ).padding(6.dp)
                ) {
                    Text(if (clip.favorite) "★" else "☆", color = if (clip.favorite) C.Gold else C.Dim, fontSize = 22.sp)
                }
            }
        }
        Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (clip.label > 0) {
                Box(
                    Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(C.byIdx(clip.label - 1))
                        .border(1.dp, C.Text.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                )
                Spacer(Modifier.width(5.dp))
            }
            RankBadge(rank, catColor, 20)
            Spacer(Modifier.width(5.dp))
            Text(clip.category, color = catColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(
                buildString {
                    if (clip.sourceApp.isNotBlank()) append(clip.sourceApp).append(" · ")
                    append(ClipUtil.timeAgo(clip.createdAt))
                },
                color = C.Dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
        }
        if (!compact && (clip.pinned || clip.seenCount > 1 || isFresh || clip.hidden)) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (isFresh) Badge("NEW", C.Mint)
                if (clip.pinned) Badge("▲ PINNED", C.Gold)
                if (clip.seenCount > 1) Badge("SEEN BEFORE ×${clip.seenCount}", C.Violet)
                if (clip.hidden) Badge("HIDDEN", C.Pink)
            }
        }
    }
}

@Composable
fun Badge(text: String, color: Color) {
    Box(
        Modifier.padding(end = 6.dp).clip(RoundedCornerShape(2.dp)).background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    }
}

fun shareManyClips(ctx: android.content.Context, store: ClipStore, list: List<Clip>) {
    if (list.isEmpty()) {
        store.lastMsg = "Nothing selected"
        return
    }
    try {
        val images = list.filter { it.imagePath != null }
        val texts = list.filter { it.imagePath == null && it.text.isNotBlank() }.map { it.text }
        if (images.size > 1) {
            val uris = ArrayList<android.net.Uri>()
            for (c in images) {
                val f = File(store.imageDir, c.imagePath!!)
                uris.add(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f))
            }
            val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(i, "Share images").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (images.size == 1) {
            val c = images.first()
            val f = File(store.imageDir, c.imagePath!!)
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(i, "Share clip").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            if (texts.size > 1) {
                val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "text/plain"
                    putStringArrayListExtra(Intent.EXTRA_TEXT, ArrayList(texts))
                }
                ctx.startActivity(Intent.createChooser(i, "Share clips").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                val joined = if (texts.size == 1) texts.first() else texts.joinToString("\n\n")
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, joined)
                }
                ctx.startActivity(Intent.createChooser(i, "Share clips").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        store.lastMsg = "Sharing ${list.size} clip(s)"
    } catch (_: Throwable) {
        store.lastMsg = "Couldn't share"
    }
}
