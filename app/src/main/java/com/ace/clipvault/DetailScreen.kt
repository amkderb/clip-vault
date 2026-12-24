package com.ace.clipvault

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File

@Composable
fun DetailScreen(store: ClipStore, clipId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val clip = store.find(clipId)
    if (clip == null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            ScreenHeader("CLIP", onBack = onBack)
            Text("This clip is gone", color = C.Muted, fontSize = 13.sp)
        }
        return
    }
    var revealed by remember(clipId) { mutableStateOf(false) }
    var name by remember(clipId) { mutableStateOf(clip.title) }
    var editText by remember(clipId, clip.text) { mutableStateOf(clip.text) }
    var tags by remember(clipId) { mutableStateOf(clip.tags.joinToString(", ")) }
    var confirmDel by remember(clipId) { mutableStateOf(false) }
    var qrBitmap by remember(clipId) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var qrResult by remember(clipId) { mutableStateOf("") }
    var zoom by remember(clipId) { mutableStateOf(1f) }
    var pan by remember(clipId) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val catColor = CatColors.colorOf(clip.category, store.customCats)
    val rev = store.rev
    val ts = store.textScale()
    val rank = CatColors.rankOf(clip.category, store.customCats)

    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
        ScreenHeader(if (clip.isMaskedNow() && !revealed) "SENSITIVE CLIP" else clip.displayName(), onBack = onBack, right = rank)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            // content
            KCard(accent = catColor) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(clip.type, 36)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (clip.isMaskedNow() && !revealed) "Sensitive clip" else clip.displayName(), color = C.Text, fontSize = (15f * ts).sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${clip.category} · RANK $rank · ${ClipUtil.timeAgo(clip.createdAt)}",
                            color = catColor, fontSize = 10.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (clip.imagePath != null) {
                    val bmp = remember(clip.imagePath) { runCatching { BitmapFactory.decodeFile(File(store.imageDir, clip.imagePath!!).absolutePath) }.getOrNull() }
                    if (bmp != null) {
                        Box(
                            Modifier.fillMaxWidth()
                                .pointerInput(clip.imagePath) {
                                    detectTransformGestures { _, panDelta, zoomDelta, _ ->
                                        val next = (zoom * zoomDelta).coerceIn(1f, 5f)
                                        zoom = next
                                        if (next > 1.05f) {
                                            pan = androidx.compose.ui.geometry.Offset(
                                                (pan.x + panDelta.x).coerceIn(-1000f, 1000f),
                                                (pan.y + panDelta.y).coerceIn(-1000f, 1000f)
                                            )
                                            if (next > 1.2f) store.awardEgg("zoom_img")
                                        } else {
                                            pan = androidx.compose.ui.geometry.Offset.Zero
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Clip image",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                    .clip(RoundedCornerShape(3.dp)).border(1.dp, C.Border, RoundedCornerShape(3.dp))
                                    .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val zs = "%.1f".format(java.util.Locale.US, zoom)
                            Text(if (zoom > 1.05f) "Zoomed ${zs}× - drag to pan" else "Pinch to zoom the image", color = C.Dim, fontSize = 10.sp, modifier = Modifier.weight(1f))
                            if (zoom > 1.05f) {
                                SmallBtn("FIT", C.Mint) { zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                val masked = clip.isMaskedNow() && !revealed
                Text(
                    text = if (masked) "\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022" else if (clip.text.isBlank()) "(image clip)" else clip.text,
                    color = C.Text, fontSize = (14f * ts).sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    buildString {
                        append("Source: ").append(if (clip.sourceApp.isBlank()) "Clipboard" else clip.sourceApp)
                        append(" · Used ").append(clip.useCount).append("×")
                        if (clip.seenCount > 1) append(" · SEEN BEFORE ×").append(clip.seenCount)
                        if (clip.expiryAt != null) append(" · AUTO-DELETE IN ").append(ClipUtil.timeLeft(clip.expiryAt!!))
                    },
                    color = C.Dim, fontSize = 10.sp
                )
                if (clip.tags.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("#" + clip.tags.joinToString(" #"), color = C.Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))

            // actions
            KCard {
                Row(Modifier.fillMaxWidth()) {
                    PButton("COPY", modifier = Modifier.weight(1f)) { if (clip.isMaskedNow() && !revealed) store.lastMsg = "Reveal the clip first" else store.copyClip(clip.id) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("SHARE", modifier = Modifier.weight(1f)) { if (clip.isMaskedNow() && !revealed) store.lastMsg = "Reveal the clip first" else shareClip(ctx, store, clip) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PGhostButton(if (clip.pinned) "UNPIN" else "PIN TO TOP", modifier = Modifier.weight(1f), fg = C.Gold) { store.togglePin(clip.id) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton(if (clip.favorite) "★ FAVOURITE" else "☆ FAVOURITE", modifier = Modifier.weight(1f), fg = C.Gold) { store.toggleFavorite(clip.id) }
                }
                if (clip.isMaskedNow()) {
                    Spacer(Modifier.height(8.dp))
                    PGhostButton(if (revealed) "HIDE CONTENT" else "REVEAL CONTENT", modifier = Modifier.fillMaxWidth(), fg = C.Mint) {
                        revealed = !revealed
                    }
                }
                if (clip.type == ClipType.LINK || clip.text.contains("http")) {
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("CLEAN LINK", modifier = Modifier.fillMaxWidth(), fg = C.Mint) { store.cleanLinkAction(clip.id) }
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("OPEN LINK", modifier = Modifier.fillMaxWidth()) {
                        try {
                            val url = clip.text.trim().let { if (it.startsWith("http")) it else "https://$it" }
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Throwable) {
                            store.lastMsg = "No browser to open it"
                        }
                    }
                }
                if (clip.type == ClipType.NUMBER || clip.type == ClipType.ADDRESS || ClipUtil.isPhoneLike(clip.text)) {
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("DIAL NUMBER", modifier = Modifier.fillMaxWidth()) {
                        try {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + clip.text.filter { it.isDigit() || it == '+' })).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Throwable) {
                            store.lastMsg = "Couldn't open the dialer"
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PGhostButton("WHATSAPP", modifier = Modifier.weight(1f), fg = C.Lime) {
                            try {
                                val d = ClipUtil.phoneDigits(clip.text).trimStart('+')
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Throwable) {
                                store.lastMsg = "No app to open WhatsApp"
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("SMS", modifier = Modifier.weight(1f), fg = C.Mint) {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + ClipUtil.phoneDigits(clip.text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Throwable) {
                                store.lastMsg = "No SMS app"
                            }
                        }
                    }
                }
                if (clip.type == ClipType.ADDRESS) {
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("OPEN IN MAPS", modifier = Modifier.fillMaxWidth(), fg = C.Mint) {
                        try {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(clip.text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Throwable) {
                            store.lastMsg = "No maps app"
                        }
                    }
                }
                val emailAddr = ClipUtil.firstEmail(clip.text)
                if (emailAddr != null) {
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("EMAIL $emailAddr", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                        try {
                            ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$emailAddr")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Throwable) {
                            store.lastMsg = "No email app"
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PGhostButton("QR CODE", modifier = Modifier.weight(1f), fg = C.Mint) {
                        if (clip.isMaskedNow() && !revealed) {
                            store.lastMsg = "Reveal the clip first"
                        } else if (clip.text.isNotBlank()) {
                            qrBitmap = QrUtil.make(clip.text)
                            if (qrBitmap != null) store.awardEgg("first_qr") else store.lastMsg = "Couldn't make a QR code"
                        } else {
                            store.lastMsg = "Images have no text for a QR code"
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("APPEND CLIPBOARD", modifier = Modifier.weight(1f)) { store.appendFromClipboard(clip.id) }
                }
                Spacer(Modifier.height(8.dp))
                PGhostButton("EXPORT .TXT", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                    if (clip.isMaskedNow() && !revealed) {
                        store.lastMsg = "Reveal the clip first"
                    } else {
                        val p = store.exportClipTxt(clip.id)
                        if (p == null) store.lastMsg = "Couldn't export the clip" else shareFile(ctx, store, p, "text/plain", "Share clip file")
                    }
                }
                if (clip.imagePath != null) {
                    Spacer(Modifier.height(8.dp))
                    PGhostButton("SCAN QR IN IMAGE", modifier = Modifier.fillMaxWidth(), fg = C.Gold) {
                        val res = QrUtil.scan(File(store.imageDir, clip.imagePath!!).absolutePath)
                        if (res.isNullOrBlank()) {
                            store.lastMsg = "No QR code found in this image"
                        } else {
                            qrResult = res
                            store.awardEgg("qr_scan")
                            store.lastMsg = "[SYSTEM] QR decoded"
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // edit text in app (hidden while a sensitive clip is still masked)
            if (!(clip.isMaskedNow() && !revealed)) {
            KCard(accent = C.Mint) {
                SectionTitle("EDIT TEXT", right = "IN-APP", color = C.Mint)
                KField(editText, { editText = it }, "Clip text", "Edit clip text field", multiline = true)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PButton("SAVE TEXT", modifier = Modifier.weight(1f)) { store.updateClipText(clip.id, editText) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("RESET", modifier = Modifier.weight(1f)) { editText = clip.text }
                }
                Spacer(Modifier.height(4.dp))
                Text("Fix a typo or rewrite it - the clip keeps its name, tags and history.", color = C.Muted, fontSize = 11.sp)
            }
            }
            Spacer(Modifier.height(10.dp))

            if (qrBitmap != null) {
                Spacer(Modifier.height(10.dp))
                KCard(accent = C.Gold) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("QR CODE · scan to open", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.8.sp, modifier = Modifier.weight(1f))
                        SmallBtn("CLOSE", C.Muted) { qrBitmap = null }
                    }
                    Spacer(Modifier.height(8.dp))
                    val bmp = qrBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(), contentDescription = "QR code",
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(3.dp))
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Made offline on this phone · no internet needed", color = C.Dim, fontSize = 10.sp)
                }
            }
            if (qrResult.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                KCard(accent = C.Mint) {
                    Text("QR RESULT", color = C.Mint, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(qrResult, color = C.Text, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        PGhostButton("SAVE AS NEW CLIP", modifier = Modifier.weight(1f), fg = C.Mint) {
                            store.captureText(qrResult, "QR scan")
                            store.lastMsg = "[SYSTEM] Saved as new clip"
                            qrResult = ""
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("DISMISS", modifier = Modifier.weight(1f)) { qrResult = "" }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // rename
            KCard(accent = C.Gold) {
                SectionTitle("CUSTOM NAME", color = C.Gold)
                KField(name, { name = it }, "Clip name", "Clip name field")
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PButton("SAVE NAME", modifier = Modifier.weight(1f)) { store.rename(clip.id, name) }
                    Spacer(Modifier.width(8.dp))
                    PGhostButton("CLEAR NAME", modifier = Modifier.weight(1f)) { name = ""; store.rename(clip.id, "") }
                }
            }
            Spacer(Modifier.height(10.dp))

            // category
            KCard(accent = catColor) {
                SectionTitle("CATEGORY", right = "RANK $rank", color = catColor)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    for (cn in store.allCategoryNames()) {
                        PChip(cn, clip.category == cn, CatColors.colorOf(cn, store.customCats)) {
                            store.setCategory(clip.id, cn)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Ranks: E Text · D Images · C Numbers · B Links · A Contacts · S Codes", color = C.Dim, fontSize = 10.sp)
            }
            Spacer(Modifier.height(10.dp))

            // colour label
            KCard(accent = C.Cyan) {
                SectionTitle("COLOUR LABEL", right = "LABEL: ${store.labelName(clip.label)}", color = C.Cyan)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("NONE", clip.label == 0, C.Muted) { store.setLabel(clip.id, 0) }
                    for (i in 0 until 8) {
                        PChip(C.ColorNames[i], clip.label == i + 1, C.byIdx(i)) {
                            store.setLabel(clip.id, if (clip.label == i + 1) 0 else i + 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // tags
            KCard {
                SectionTitle("TAGS & FOLDERS")
                KField(tags, { tags = it }, "Tags (comma separated)", "Tags field")
                Spacer(Modifier.height(8.dp))
                PButton("SAVE TAGS", modifier = Modifier.fillMaxWidth()) { store.setTags(clip.id, tags) }
            }
            Spacer(Modifier.height(10.dp))

            // protection
            KCard(accent = if (clip.sensitive) C.Danger else C.Border) {
                SectionTitle("PROTECTION")
                SwitchRow(
                    "Sensitive clip",
                    "Shown as dots until revealed; starts a 24h auto-delete timer",
                    clip.sensitive
                ) { store.setSensitive(clip.id, it) }
                SwitchRow(
                    "Hidden clip",
                    "Only shows after the secret PIN is entered in Settings",
                    clip.hidden
                ) { store.toggleHidden(clip.id) }
                Spacer(Modifier.height(4.dp))
                Text("AUTO-DELETE TIMER", color = C.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("OFF", clip.expiryAt == null, C.Mint) { store.setExpiry(clip.id, null) }
                    PChip("1 HOUR", clip.expiryAt != null && clip.expiryAt!! - System.currentTimeMillis() <= 3600_000L, C.Gold) { store.setExpiry(clip.id, 1) }
                    PChip("24 HOURS", clip.expiryAt != null && clip.expiryAt!! - System.currentTimeMillis() > 3600_000L, C.Gold) { store.setExpiry(clip.id, 24) }
                    PChip("7 DAYS", false, C.Gold) { store.setExpiry(clip.id, 168) }
                }
                if (clip.expiryAt != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Deletes itself in ${ClipUtil.timeLeft(clip.expiryAt!!)}", color = C.Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))

            // text tools
            if (clip.imagePath == null && !(clip.isMaskedNow() && !revealed)) {
                KCard(accent = C.Mint) {
                    SectionTitle("TEXT TOOLS", right = "WORDS: ${ClipUtil.wordCount(clip.text)}", color = C.Mint)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        PChip("UPPER", false, C.Mint) { store.wordOps(clip.id, "UPPER") }
                        PChip("lower", false, C.Mint) { store.wordOps(clip.id, "lower") }
                        PChip("TRIM", false, C.Mint) { store.wordOps(clip.id, "TRIM") }
                        PChip("NO LINE BREAKS", false, C.Mint) { store.wordOps(clip.id, "NO LINE BREAKS") }
                        PChip("SQUASH", false, C.Mint) { store.wordOps(clip.id, "SQUASH") }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // snippets (reusable text templates)
            if (clip.imagePath == null && !(clip.isMaskedNow() && !revealed)) {
                KCard(accent = C.Cyan) {
                    SectionTitle("SNIPPETS", right = if (store.snippets.isEmpty()) "NONE YET" else "${store.snippets.size} READY", color = C.Cyan)
                    if (store.snippets.isEmpty()) {
                        Text("Add reusable text templates in Settings > VAULT TOOLS > SNIPPETS, then drop one into a clip with a tap.", color = C.Muted, fontSize = 11.sp)
                    } else {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            for ((si, sn) in store.snippets.toList().withIndex()) {
                                PChip(sn.name, false, C.Cyan) { store.insertSnippet(clip.id, si) }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Tap a snippet to append its text to this clip.", color = C.Muted, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // reminder
            KCard(accent = C.Violet) {
                SectionTitle("REMIND ME", color = C.Violet)
                val rem = store.reminderFor(clip.id)
                if (rem != null) {
                    Text("Reminder set for " + ClipUtil.fullDate(rem.at), color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    PGhostButton("CANCEL REMINDER", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { store.cancelReminder(clip.id) }
                } else {
                    Text("Get a notification about this clip later", color = C.Muted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    PChip("IN 1 HOUR", false, C.Violet) { store.setReminder(clip.id, System.currentTimeMillis() + 3600_000L) }
                    PChip("IN 3 HOURS", false, C.Violet) { store.setReminder(clip.id, System.currentTimeMillis() + 3 * 3600_000L) }
                    PChip("TOMORROW 9:00", false, C.Violet) {
                        val cal = java.util.Calendar.getInstance()
                        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                        cal.set(java.util.Calendar.HOUR_OF_DAY, 9)
                        cal.set(java.util.Calendar.MINUTE, 0)
                        cal.set(java.util.Calendar.SECOND, 0)
                        cal.set(java.util.Calendar.MILLISECOND, 0)
                        store.setReminder(clip.id, cal.timeInMillis)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // delete
            if (!confirmDel) {
                PGhostButton("DELETE", modifier = Modifier.fillMaxWidth(), fg = C.Danger) { confirmDel = true }
            } else {
                KCard(accent = C.Danger) {
                    Text("DELETE THIS CLIP?", color = C.Danger, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        PButton("YES, DELETE", modifier = Modifier.weight(1f), bg = C.Danger, fg = C.Text) {
                            store.deleteClip(clip.id)
                            onBack()
                        }
                        Spacer(Modifier.width(8.dp))
                        PGhostButton("CANCEL", modifier = Modifier.weight(1f)) { confirmDel = false }
                    }
                }
            }
        }
    }
}

fun shareClip(ctx: android.content.Context, store: ClipStore, clip: Clip) {
    try {
        if (clip.imagePath != null) {
            val f = File(store.imageDir, clip.imagePath!!)
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(i, "Share image").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, clip.text)
            }
            ctx.startActivity(Intent.createChooser(i, "Share clip").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    } catch (_: Throwable) {
        store.lastMsg = "Couldn't share"
    }
}
