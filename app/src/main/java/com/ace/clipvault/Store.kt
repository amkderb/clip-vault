package com.ace.clipvault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class CustomCat(val name: String, val colorIdx: Int)
data class LogEntry(val at: Long, val action: String, val title: String, val clipId: String)
data class Reminder(val clipId: String, val at: Long)
data class TrashEntry(val clip: Clip, val deletedAt: Long)
data class AutoTag(val keyword: String, val tag: String)
data class SmartFolder(val name: String, val query: String, val filter: String, val dateFilter: Int)
data class Snippet(val name: String, val text: String)

class ClipStore private constructor(context: Context) {
    val app: Context = context.applicationContext
    val main = Handler(Looper.getMainLooper())

    val clips = mutableStateListOf<Clip>()
    val customCats = mutableStateListOf<CustomCat>()
    val log = mutableStateListOf<LogEntry>()
    val eggsFound = mutableStateMapOf<String, Long>()
    val reminders = mutableStateListOf<Reminder>()
    val searchHistory = mutableStateListOf<String>()
    val trash = mutableStateListOf<TrashEntry>()
    val lastClearedSearches = mutableStateListOf<String>()
    val savedFilters = mutableStateListOf<String>()
    val autoTags = mutableStateListOf<AutoTag>()
    val smartFolders = mutableStateListOf<SmartFolder>()
    val snippets = mutableStateListOf<Snippet>()
    val days = mutableMapOf<String, Int>()

    var unlocked by mutableStateOf(false)
    var hasVault by mutableStateOf(false)
    var setupPaused by mutableStateOf(false)
    var hiddenUnlocked by mutableStateOf(false)
    var lastMsg by mutableStateOf("")
    var freshId by mutableStateOf<String?>(null)
    var rev by mutableStateOf(0)
    var confettiTick by mutableStateOf(0)
    var eggFxTitle by mutableStateOf("")
    var eggFxSub by mutableStateOf("")
    var eggFxTick by mutableStateOf(0)

    var pinHash: String = ""
    var pinSalt: String = ""
    var recHash: String = ""
    var recSalt: String = ""
    var hiddenPinHash: String = ""
    var hiddenPinSalt: String = ""

    var watchOn by mutableStateOf(true)
    var notifyPinned by mutableStateOf(true)
    var feedbackOn by mutableStateOf(true)
    var soundOn by mutableStateOf(true)
    var idleLockMin by mutableStateOf(0)
    var shakeOn by mutableStateOf(false)
    var lockOnLeave by mutableStateOf(true)
    var biometricOn by mutableStateOf(false)
    var sortMode by mutableStateOf(0)
    var themeIdx by mutableStateOf(0)
    var clipClearSec by mutableStateOf(0)
    var textScaleIdx by mutableStateOf(1)
    var compactCards by mutableStateOf(false)
    var imageQualityIdx by mutableStateOf(1)
    var lockDelaySec by mutableStateOf(0)
    var lastBackupAt by mutableStateOf(0L)
    var backupReminderOn by mutableStateOf(true)
    var undoIds by mutableStateOf<List<String>>(emptyList())
    var undoSeq by mutableStateOf(0)

    var lastSelfCopy: String = ""
    var lastSelfCopyAt: Long = 0L
    @Volatile var lastTouchAt: Long = System.currentTimeMillis()
    var wrongPinCount: Int = 0
    var lockoutUntil by mutableStateOf(0L)
    var backupDays by mutableStateOf(14)

    private val counters = mutableMapOf<String, Int>()
    private var loading = true
    private val token = SecureRandom()

    // transient pending work handed to the UI
    var pendingText by mutableStateOf<String?>(null)
    var pendingImageUri by mutableStateOf<Uri?>(null)
    var pendingImageUris by mutableStateOf<List<Uri>>(emptyList())
    var pendingQuickNote by mutableStateOf(false)
    var pendingCaptureNow by mutableStateOf(false)
    var pendingOpenClipId by mutableStateOf<String?>(null)

    val file: File get() = File(app.filesDir, "clips.json")
    val imageDir: File get() = File(app.filesDir, "images").apply { mkdirs() }
    val exportDir: File get() = File(app.filesDir, "export").apply { mkdirs() }

    init {
        load()
        loading = false
        C.applyTheme(themeIdx)
        rescheduleReminders()
    }

    companion object {
        @Volatile
        private var instance: ClipStore? = null

        fun get(ctx: Context): ClipStore = instance ?: synchronized(this) {
            instance ?: ClipStore(ctx).also { instance = it }
        }

        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val PBKDF2_ITER = 40_000
    }

    // ---------- persistence ----------

    private fun load() {
        try {
            if (!file.exists()) return
            val root = JSONObject(file.readText())
            hasVault = root.optBoolean("hasVault", false)
            val sec = root.optJSONObject("security")
            if (sec != null) {
                pinHash = sec.optString("pinHash", "")
                pinSalt = sec.optString("pinSalt", "")
                recHash = sec.optString("recHash", "")
                recSalt = sec.optString("recSalt", "")
                hiddenPinHash = sec.optString("hiddenPinHash", "")
                hiddenPinSalt = sec.optString("hiddenPinSalt", "")
                wrongPinCount = sec.optInt("wrongPinCount", 0)
                lockoutUntil = sec.optLong("lockoutUntil", 0L)
            }
            val st = root.optJSONObject("settings")
            if (st != null) {
                watchOn = st.optBoolean("watchOn", true)
                notifyPinned = st.optBoolean("notifyPinned", true)
                feedbackOn = st.optBoolean("feedbackOn", true)
                soundOn = st.optBoolean("soundOn", true)
                idleLockMin = st.optInt("idleLockMin", 0).coerceIn(0, 60)
                shakeOn = st.optBoolean("shakeOn", false)
                lockOnLeave = st.optBoolean("lockOnLeave", true)
                biometricOn = st.optBoolean("biometricOn", false)
                sortMode = st.optInt("sortMode", 0)
                themeIdx = st.optInt("theme", 0)
                clipClearSec = st.optInt("clipClearSec", 0)
                textScaleIdx = st.optInt("textScaleIdx", 1)
                compactCards = st.optBoolean("compactCards", false)
                imageQualityIdx = st.optInt("imageQualityIdx", 1)
                lockDelaySec = st.optInt("lockDelay", 0)
                lastBackupAt = st.optLong("lastBackupAt", 0L)
                backupReminderOn = st.optBoolean("backupReminderOn", true)
                backupDays = st.optInt("backupDays", 14).coerceIn(1, 90)
                val ccMap = st.optJSONObject("catColors")
                if (ccMap != null) {
                    val m = mutableMapOf<String, Int>()
                    for (k in ccMap.keys()) m[k] = ccMap.optInt(k, 0)
                    CatColors.overrides = m
                }
            }
            val rm = root.optJSONArray("reminders")
            if (rm != null) {
                for (i in 0 until rm.length()) {
                    val o = rm.getJSONObject(i)
                    val cid = o.optString("clipId")
                    if (cid.isNotBlank()) reminders.add(Reminder(cid, o.optLong("at")))
                }
            }
            val sh = root.optJSONArray("searches")
            if (sh != null) {
                for (i in 0 until sh.length()) {
                    val q = sh.optString(i)
                    if (q.isNotBlank()) searchHistory.add(q)
                }
            }
            val sf = root.optJSONArray("savedFilters")
            if (sf != null) {
                for (i in 0 until sf.length()) {
                    val q = sf.optString(i)
                    if (q.isNotBlank()) savedFilters.add(q)
                }
            }
            val at = root.optJSONArray("autoTags")
            if (at != null) {
                for (i in 0 until at.length()) {
                    val o = at.getJSONObject(i)
                    val k = o.optString("keyword")
                    val t = o.optString("tag")
                    if (k.isNotBlank() && t.isNotBlank()) autoTags.add(AutoTag(k, t))
                }
            }
            val sfo = root.optJSONArray("smartFolders")
            if (sfo != null) {
                for (i in 0 until sfo.length()) {
                    val o = sfo.optJSONObject(i) ?: continue
                    val n = o.optString("name")
                    if (n.isNotBlank()) smartFolders.add(SmartFolder(n, o.optString("query", ""), o.optString("filter", "ALL"), o.optInt("dateFilter", 0)))
                }
            }
            val snp = root.optJSONArray("snippets")
            if (snp != null) {
                for (i in 0 until snp.length()) {
                    val o = snp.optJSONObject(i) ?: continue
                    val n = o.optString("name")
                    val t = o.optString("text")
                    if (n.isNotBlank() && t.isNotBlank()) snippets.add(Snippet(n, t))
                }
            }
            val cc = root.optJSONArray("categories")
            if (cc != null) {
                for (i in 0 until cc.length()) {
                    val o = cc.getJSONObject(i)
                    customCats.add(CustomCat(o.optString("name"), o.optInt("colorIdx", 0)))
                }
            }
            val cl = root.optJSONArray("clips")
            if (cl != null) {
                for (i in 0 until cl.length()) {
                    val c = Clip.fromJson(cl.getJSONObject(i))
                    if (c.imagePath != null && !File(imageDir, c.imagePath).exists()) continue
                    clips.add(c)
                }
            }
            val lg = root.optJSONArray("activity")
            if (lg != null) {
                for (i in 0 until lg.length()) {
                    val o = lg.getJSONObject(i)
                    log.add(LogEntry(o.optLong("at"), o.optString("action"), o.optString("title"), o.optString("clipId")))
                }
            }
            val eg = root.optJSONObject("eggs")
            if (eg != null) {
                for (k in eg.keys()) eggsFound[k] = eg.optLong(k)
            }
            val cn = root.optJSONObject("counters")
            if (cn != null) {
                for (k in cn.keys()) counters[k] = cn.optInt(k)
            }
            val dy = root.optJSONObject("days")
            if (dy != null) {
                for (k in dy.keys()) days[k] = dy.optInt(k, 0)
            }
            val tr = root.optJSONArray("trash")
            if (tr != null) {
                val cutoff = System.currentTimeMillis() - 30L * 86400_000L
                for (i in 0 until tr.length()) {
                    val o = tr.getJSONObject(i)
                    val co = o.optJSONObject("clip") ?: continue
                    val c = Clip.fromJson(co)
                    val at = o.optLong("deletedAt", 0L)
                    if (at < cutoff) {
                        if (c.imagePath != null) try { File(imageDir, c.imagePath!!).delete() } catch (_: Throwable) {}
                        continue
                    }
                    if (c.imagePath != null && !File(imageDir, c.imagePath!!).exists()) continue
                    trash.add(TrashEntry(c, at))
                }
            }
            sweepExpired(silent = true)
        } catch (_: Throwable) {
        }
    }

    fun save() {
        try {
            val root = JSONObject()
            root.put("hasVault", hasVault)
            val sec = JSONObject()
            sec.put("pinHash", pinHash)
            sec.put("pinSalt", pinSalt)
            sec.put("recHash", recHash)
            sec.put("recSalt", recSalt)
            sec.put("hiddenPinHash", hiddenPinHash)
            sec.put("hiddenPinSalt", hiddenPinSalt)
            sec.put("wrongPinCount", wrongPinCount)
            sec.put("lockoutUntil", lockoutUntil)
            root.put("security", sec)
            val st = JSONObject()
            st.put("watchOn", watchOn)
            st.put("notifyPinned", notifyPinned)
            st.put("feedbackOn", feedbackOn)
            st.put("soundOn", soundOn)
            st.put("idleLockMin", idleLockMin)
            st.put("shakeOn", shakeOn)
            st.put("lockOnLeave", lockOnLeave)
            st.put("biometricOn", biometricOn)
            st.put("sortMode", sortMode)
            st.put("theme", themeIdx)
            st.put("lockDelay", lockDelaySec)
            st.put("lastBackupAt", lastBackupAt)
            st.put("backupReminderOn", backupReminderOn)
            st.put("backupDays", backupDays)
            st.put("clipClearSec", clipClearSec)
            st.put("textScaleIdx", textScaleIdx)
            st.put("compactCards", compactCards)
            st.put("imageQualityIdx", imageQualityIdx)
            val ccMap = JSONObject()
            for ((k, v) in CatColors.overrides) ccMap.put(k, v)
            st.put("catColors", ccMap)
            root.put("settings", st)
            val rms = JSONArray()
            for (r in reminders) rms.put(JSONObject().put("clipId", r.clipId).put("at", r.at))
            root.put("reminders", rms)
            val sh = JSONArray()
            for (q in searchHistory) sh.put(q)
            root.put("searches", sh)
            val sv = JSONArray()
            for (q in savedFilters) sv.put(q)
            root.put("savedFilters", sv)
            val ats = JSONArray()
            for (r in autoTags) ats.put(JSONObject().put("keyword", r.keyword).put("tag", r.tag))
            root.put("autoTags", ats)
            val sfo = JSONArray()
            for (f in smartFolders) sfo.put(JSONObject().put("name", f.name).put("query", f.query).put("filter", f.filter).put("dateFilter", f.dateFilter))
            root.put("smartFolders", sfo)
            val snp = JSONArray()
            for (sn in snippets) snp.put(JSONObject().put("name", sn.name).put("text", sn.text))
            root.put("snippets", snp)
            val cc = JSONArray()
            for (c in customCats) cc.put(JSONObject().put("name", c.name).put("colorIdx", c.colorIdx))
            root.put("categories", cc)
            val cl = JSONArray()
            for (c in clips) cl.put(c.toJson())
            root.put("clips", cl)
            val lg = JSONArray()
            for (e in log.take(200)) lg.put(JSONObject().put("at", e.at).put("action", e.action).put("title", e.title).put("clipId", e.clipId))
            root.put("activity", lg)
            val eg = JSONObject()
            for ((k, v) in eggsFound) eg.put(k, v)
            root.put("eggs", eg)
            val cn = JSONObject()
            for ((k, v) in counters) cn.put(k, v)
            root.put("counters", cn)
            val dy = JSONObject()
            for ((k, v) in days) dy.put(k, v)
            root.put("days", dy)
            val tr = JSONArray()
            for (e in trash.take(50)) tr.put(JSONObject().put("clip", e.clip.toJson()).put("deletedAt", e.deletedAt))
            root.put("trash", tr)
            val tmp = File(app.filesDir, "clips.json.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(file)
        } catch (_: Throwable) {
        }
        rev += 1
        if (!loading) try { WidgetUpdater.update(app) } catch (_: Throwable) {}
    }

    private fun addLog(action: String, clip: Clip?) {
        log.add(0, LogEntry(System.currentTimeMillis(), action, clip?.displayName() ?: "", clip?.id ?: ""))
        while (log.size > 200) log.removeAt(log.size - 1)
    }

    // ---------- security ----------

    private fun hash(salt: String, value: String): String = ClipUtil.sha256(salt + ":" + value)

    private fun newSalt(): String {
        val b = ByteArray(16)
        token.nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    fun newRecoveryCode(): String {
        val sb = StringBuilder()
        for (g in 0 until 4) {
            if (g > 0) sb.append('-')
            for (i in 0 until 4) sb.append(ALPHABET[token.nextInt(ALPHABET.length)])
        }
        return sb.toString()
    }

    private fun normRecovery(code: String): String = code.uppercase().filter { it.isLetterOrDigit() }

    fun createVault(pin: String): String {
        pinSalt = newSalt()
        pinHash = hash(pinSalt, pin)
        val rec = newRecoveryCode()
        recSalt = newSalt()
        recHash = hash(recSalt, normRecovery(rec))
        hasVault = true
        unlocked = true
        setupPaused = true
        save()
        return rec
    }

    fun unlockWithPin(pin: String): Boolean {
        val now = System.currentTimeMillis()
        if (lockoutUntil > now) return false
        if (pinHash.isNotEmpty() && hash(pinSalt, pin) == pinHash) {
            wrongPinCount = 0
            lockoutUntil = 0L
            unlocked = true
            lastTouchAt = System.currentTimeMillis()
            val n = incCounter("unlock")
            if (n == 5) awardEgg("unlock_5")
            save()
            return true
        }
        wrongPinCount += 1
        if (wrongPinCount >= 5) {
            wrongPinCount = 0
            lockoutUntil = now + 30_000L
            awardEgg("pin_lockout")
        }
        save()
        return false
    }

    fun lockoutLeftSec(): Int = ((lockoutUntil - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)

    fun unlockWithBiometric(): Boolean {
        if (!biometricOn) return false
        unlocked = true
        lastTouchAt = System.currentTimeMillis()
        val n = incCounter("unlock")
        if (n == 5) awardEgg("unlock_5")
        save()
        return true
    }

    fun verifyRecovery(code: String): Boolean = recHash.isNotEmpty() && hash(recSalt, normRecovery(code)) == recHash

    fun resetPinWithRecovery(code: String, newPin: String): Boolean {
        if (!verifyRecovery(code)) return false
        pinSalt = newSalt()
        pinHash = hash(pinSalt, newPin)
        wrongPinCount = 0
        lockoutUntil = 0L
        save()
        return true
    }

    fun changeBackupDays(days: Int) {
        backupDays = days.coerceIn(1, 90)
        save()
        if (backupDays != 14) awardEgg("backup_days")
        lastMsg = "Backup reminder every $backupDays days"
    }

    fun changePin(old: String, newPin: String): Boolean {
        if (pinHash.isNotEmpty() && hash(pinSalt, old) != pinHash) return false
        pinSalt = newSalt()
        pinHash = hash(pinSalt, newPin)
        save()
        return true
    }

    fun setHiddenPin(pin: String) {
        hiddenPinSalt = newSalt()
        hiddenPinHash = hash(hiddenPinSalt, pin)
        save()
        awardEgg("hidden_set")
    }

    fun hasHiddenPin(): Boolean = hiddenPinHash.isNotEmpty()

    fun tryHiddenPin(pin: String): Boolean {
        if (hiddenPinHash.isNotEmpty() && hash(hiddenPinSalt, pin) == hiddenPinHash) {
            hiddenUnlocked = true
            save()
            awardEgg("hidden_unlock")
            return true
        }
        return false
    }

    fun lock() {
        val was = unlocked
        unlocked = false
        hiddenUnlocked = false
        if (was) {
            val n = incCounter("lock")
            if (n == 3) awardEgg("lock_3")
        }
        rev += 1
    }

    // ---------- settings ----------

    fun setWatch(on: Boolean) {
        watchOn = on
        save()
        WatcherCtl.sync(app)
        awardEgg("watch_toggle")
    }

    fun changeNotifyPinned(on: Boolean) { notifyPinned = on; save() }
    fun setBackupReminder(on: Boolean) { backupReminderOn = on; save() }
    fun setFeedback(on: Boolean) { feedbackOn = on; save() }
    fun setHaptics(on: Boolean) {
        feedbackOn = on
        save()
        awardEgg("haptics_toggle")
        lastMsg = if (on) "Haptics on" else "Haptics off"
    }
    fun setSound(on: Boolean) {
        soundOn = on
        save()
        lastMsg = if (on) "Sound on" else "Sound off"
    }
    fun setIdleLock(min: Int) {
        idleLockMin = min.coerceIn(0, 60)
        save()
        if (idleLockMin > 0) awardEgg("idle_lock_on")
        lastMsg = if (idleLockMin <= 0) "Idle auto-lock off" else "Auto-locks after $idleLockMin min idle"
    }
    fun setShake(on: Boolean) {
        shakeOn = on; save(); WatcherCtl.sync(app)
        if (on) awardEgg("shake_on")
    }
    fun changeLockOnLeave(on: Boolean) { lockOnLeave = on; save() }
    fun setBiometric(on: Boolean) {
        biometricOn = on; save()
        if (on) awardEgg("bio_on")
    }
    fun cycleSort(): Int {
        sortMode = (sortMode + 1) % 4
        save()
        val seen = counters["sort_seen"] ?: 0
        val mask = seen or (1 shl sortMode)
        counters["sort_seen"] = mask
        if (mask == 15) awardEgg("sort_all")
        rev += 1
        return sortMode
    }
    fun sortLabel(): String = when (sortMode) { 0 -> "NEWEST"; 1 -> "OLDEST"; 2 -> "A-Z"; else -> "MOST USED" }

    fun setTheme(i: Int) {
        themeIdx = ((i % 4) + 4) % 4
        C.applyTheme(themeIdx)
        save()
        awardEgg("theme_switch")
        lastMsg = "Theme: ${C.ThemeNames[themeIdx]}"
    }

    fun setClipClear(sec: Int) {
        clipClearSec = sec
        if (sec <= 0) ClipClear.cancel(app)
        save()
        if (sec > 0) awardEgg("clear_timer")
        lastMsg = if (sec <= 0) "Clipboard auto-clear off" else "Clipboard clears ${sec}s after copy"
    }

    fun textScale(): Float = when (textScaleIdx) { 0 -> 0.88f; 2 -> 1.16f; else -> 1f }

    fun setTextScale(i: Int) {
        textScaleIdx = i.coerceIn(0, 2)
        save()
        awardEgg("text_size")
        lastMsg = "Text size: " + when (textScaleIdx) { 0 -> "SMALL"; 2 -> "LARGE"; else -> "NORMAL" }
    }

    fun setCompactOn(on: Boolean) {
        compactCards = on
        save()
        if (on) awardEgg("compact_on")
        lastMsg = if (on) "Compact cards: ON" else "Compact cards: OFF"
    }

    fun imageMaxDim(): Int = when (imageQualityIdx) { 0 -> 1280; 2 -> 2400; else -> 1600 }
    fun imageJpegQuality(): Int = when (imageQualityIdx) { 0 -> 70; 2 -> 92; else -> 85 }

    fun setImageQuality(i: Int) {
        imageQualityIdx = i.coerceIn(0, 2)
        save()
        awardEgg("img_quality")
        lastMsg = "Image quality: " + when (imageQualityIdx) { 0 -> "SMALL"; 2 -> "SHARP"; else -> "NORMAL" }
    }

    fun setLockDelay(sec: Int) {
        lockDelaySec = sec
        save()
        lastMsg = if (sec <= 0) "Locks instantly when leaving" else "Locks ${sec}s after leaving"
    }

    fun feedback(strong: Boolean = false) {
        if (feedbackOn) {
            try {
                val v = app.getSystemService(Vibrator::class.java)
                if (v != null && v.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(if (strong) 45 else 18, VibrationEffect.DEFAULT_AMPLITUDE))
                    else @Suppress("DEPRECATION") v.vibrate(if (strong) 45 else 18)
                }
            } catch (_: Throwable) {
            }
        }
        if (soundOn) {
            try {
                val t = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
                t.startTone(if (strong) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, 70)
                main.postDelayed({ try { t.release() } catch (_: Throwable) {} }, 300)
            } catch (_: Throwable) {
            }
        }
    }

    // ---------- capture ----------

    fun isSelfCopy(text: String, label: String): Boolean {
        if (label == "Clip Vault") return true
        return text == lastSelfCopy && System.currentTimeMillis() - lastSelfCopyAt < 3000
    }

    fun captureText(raw: String, source: String = "Clipboard"): Clip? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.length > 100_000) return null
        if (text == lastSelfCopy && System.currentTimeMillis() - lastSelfCopyAt < 2500) return null
        val existing = clips.firstOrNull { it.imagePath == null && it.text == text }
        if (existing != null) {
            existing.seenCount += 1
            existing.sourceApp = if (source.isNotBlank()) source else existing.sourceApp
            freshId = existing.id
            addLog("SEEN AGAIN", existing)
            save()
            feedback(false)
            return existing
        }
        val type = ClipUtil.detectType(text, false)
        val c = Clip(
            id = UUID.randomUUID().toString(),
            text = text,
            type = type,
            category = type.category,
            sensitive = type == ClipType.CODE,
            createdAt = System.currentTimeMillis(),
            sourceApp = source
        )
        clips.add(0, c)
        applyAutoTags(c)
        freshId = c.id
        addLog("COPIED", c)
        noteDay()
        save()
        feedback(false)
        awardEgg("first_clip")
        incCounter("captured")
        if (clips.size >= 10) awardEgg("clips_10")
        if (clips.size >= 28) awardEgg("clips_28")
        if (clips.size >= 50) awardEgg("clips_50")
        if (clips.size >= 100) awardEgg("clips_100")
        when (type) {
            ClipType.LINK -> { val n = incCounter("link"); if (n >= 5) awardEgg("link_5") }
            ClipType.CODE -> { val n = incCounter("code"); if (n >= 5) awardEgg("code_5") }
            ClipType.IMAGE -> { val n = incCounter("image"); if (n >= 3) awardEgg("image_3") }
            else -> {}
        }
        return c
    }

    private fun saveImageFromUri(uri: Uri): Triple<String, String, String>? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            val maxDim = maxOf(opts.outWidth, opts.outHeight)
            val cap = imageMaxDim()
            if (maxDim > 0) while (maxDim / sample > cap) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
            val name = "img_" + UUID.randomUUID().toString().replace("-", "").take(12) + ".jpg"
            val f = File(imageDir, name)
            FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, imageJpegQuality(), it) }
            val ph = ClipUtil.dHash(bmp)
            val bytes = f.readBytes()
            Triple(name, ClipUtil.md5(bytes), ph)
        } catch (_: Throwable) {
            null
        }
    }

    fun captureImage(uri: Uri, source: String = "Clipboard"): Clip? {
        val saved = saveImageFromUri(uri) ?: return null
        val name = saved.first
        val md5 = saved.second
        val phash = saved.third
        val existing = clips.firstOrNull { it.imagePath != null && it.hash == md5 }
        if (existing != null) {
            existing.seenCount += 1
            freshId = existing.id
            addLog("SEEN AGAIN", existing)
            try { File(imageDir, name).delete() } catch (_: Throwable) {}
            save()
            feedback(false)
            return existing
        }
        val c = Clip(
            id = UUID.randomUUID().toString(),
            text = "",
            imagePath = name,
            type = ClipType.IMAGE,
            category = "Images",
            createdAt = System.currentTimeMillis(),
            sourceApp = source,
            hash = md5,
            phash = phash
        )
        clips.add(0, c)
        freshId = c.id
        addLog("IMAGE COPIED", c)
        noteDay()
        save()
        feedback(false)
        awardEgg("first_clip")
        awardEgg("first_image")
        val n = incCounter("image")
        if (n >= 3) awardEgg("image_3")
        if (clips.size >= 10) awardEgg("clips_10")
        if (clips.size >= 28) awardEgg("clips_28")
        if (clips.size >= 50) awardEgg("clips_50")
        if (clips.size >= 100) awardEgg("clips_100")
        return c
    }

    fun captureClipboard(source: String = "Clipboard"): Boolean {
        return try {
            val cm = app.getSystemService(ClipboardManager::class.java) ?: return false
            if (!cm.hasPrimaryClip()) return false
            val data = cm.primaryClip ?: return false
            val label = data.description?.label?.toString() ?: ""
            if (label == "Clip Vault") return false
            if (data.itemCount <= 0) return false
            val item = data.getItemAt(0)
            val uri = item.uri
            if (uri != null) {
                val c = captureImage(uri, source)
                return c != null
            }
            val txt = item.text?.toString() ?: item.coerceToText(app)?.toString() ?: ""
            if (txt.isBlank()) return false
            if (isSelfCopy(txt, label)) return false
            val c = captureText(txt, source)
            return c != null
        } catch (_: Throwable) {
            false
        }
    }

    fun captureFromShare(text: String?): Clip? {
        if (text.isNullOrBlank()) return null
        return captureText(text, "Shared")
    }

    fun captureFromShareUri(uri: Uri?): Clip? {
        if (uri == null) return null
        return captureImage(uri, "Shared")
    }

    // ---------- clip reminders ----------

    fun reminderFor(clipId: String): Reminder? = reminders.firstOrNull { it.clipId == clipId }

    fun setReminder(clipId: String, at: Long) {
        if (find(clipId) == null) return
        reminders.removeAll { it.clipId == clipId }
        reminders.add(Reminder(clipId, at))
        save()
        Reminders.schedule(app, clipId, at)
        awardEgg("remind_1")
        lastMsg = "Reminder set for " + SimpleDateFormat("d MMM, HH:mm", Locale.US).format(Date(at))
    }

    fun cancelReminder(clipId: String) {
        reminders.removeAll { it.clipId == clipId }
        save()
        Reminders.cancel(app, clipId)
        lastMsg = "Reminder cancelled"
    }

    fun reminderFired(clipId: String) {
        if (reminders.removeAll { it.clipId == clipId }) save()
    }

    fun rescheduleReminders() {
        try {
            val dead = reminders.filter { it.at <= System.currentTimeMillis() - 60_000L || find(it.clipId) == null }
            if (dead.isNotEmpty()) {
                reminders.removeAll { it in dead }
                save()
            }
            for (r in reminders) Reminders.schedule(app, r.clipId, r.at)
        } catch (_: Throwable) {
        }
    }

    // ---------- bulk actions (select mode) ----------

    fun favoriteMany(ids: List<String>, on: Boolean) {
        var n = 0
        for (id in ids) {
            val c = find(id) ?: continue
            if (c.favorite != on) { c.favorite = on; n++ }
        }
        save()
        feedback(false)
        if (on && n > 0) {
            awardEgg("first_fav")
            val k = incCounter("fav")
            if (k >= 5) awardEgg("fav_5")
        }
        lastMsg = if (on) "$n clip(s) favourited" else "$n clip(s) unfavourited"
    }

    fun pinMany(ids: List<String>, on: Boolean) {
        var n = 0
        for (id in ids) {
            val c = find(id) ?: continue
            if (c.pinned != on) { c.pinned = on; n++ }
        }
        save()
        if (on && n > 0) {
            awardEgg("first_pin")
            val k = incCounter("pin")
            if (k >= 3) awardEgg("pin_3")
        }
        lastMsg = if (on) "$n clip(s) pinned" else "$n clip(s) unpinned"
    }

    fun hideMany(ids: List<String>, on: Boolean) {
        for (id in ids) {
            val c = find(id) ?: continue
            c.hidden = on
        }
        save()
        lastMsg = if (on) "${ids.size} clip(s) hidden" else "${ids.size} clip(s) unhidden"
    }

    fun moveMany(ids: List<String>, cat: String) {
        for (id in ids) {
            val c = find(id) ?: continue
            c.category = cat
        }
        save()
        lastMsg = "${ids.size} clip(s) moved to $cat"
    }

    fun deleteMany(ids: List<String>) {
        var n = 0
        val moved = mutableListOf<String>()
        for (id in ids) {
            val c = find(id) ?: continue
            clips.remove(c)
            if (freshId == id) freshId = null
            moveToTrash(c)
            moved.add(id)
            addLog("DELETED", c)
            if (reminders.any { it.clipId == id }) {
                reminders.removeAll { it.clipId == id }
                Reminders.cancel(app, id)
            }
            n++
        }
        if (n > 0) setUndo(moved)
        save()
        awardEgg("first_delete")
        lastMsg = "$n clip(s) moved to trash"
    }

    fun mergeMany(orderedIds: List<String>): Clip? {
        val list = orderedIds.mapNotNull { find(it) }
        val textList = list.filter { it.imagePath == null && it.text.isNotBlank() }
        if (textList.size < 2) {
            lastMsg = "Pick two or more text clips to merge"
            return null
        }
        val keep = textList.first()
        keep.text = textList.joinToString("\n\n") { it.text.trim() }
        keep.type = ClipUtil.detectType(keep.text, false)
        keep.seenCount = maxOf(keep.seenCount, list.sumOf { it.seenCount })
        for (c in list) {
            if (c.id == keep.id) continue
            clips.remove(c)
            if (freshId == c.id) freshId = null
            moveToTrash(c)
            addLog("MERGED", c)
            if (reminders.any { it.clipId == c.id }) {
                reminders.removeAll { it.clipId == c.id }
                Reminders.cancel(app, c.id)
            }
        }
        addLog("MERGED", keep)
        save()
        awardEgg("merge_1")
        lastMsg = "Merged ${textList.size} clips into 1"
        return keep
    }

    // ---------- trash & undo ----------

    private fun moveToTrash(c: Clip) {
        trash.add(0, TrashEntry(c, System.currentTimeMillis()))
        while (trash.size > 50) {
            val old = trash.removeAt(trash.size - 1)
            if (old.clip.imagePath != null) try { File(imageDir, old.clip.imagePath!!).delete() } catch (_: Throwable) {}
        }
    }

    private fun setUndo(ids: List<String>) {
        undoIds = ids
        undoSeq += 1
    }

    fun clearUndo() {
        undoIds = emptyList()
    }

    fun canUndo(): Boolean = undoIds.isNotEmpty()

    fun undoLastDelete(): Boolean {
        val ids = undoIds.toSet()
        if (ids.isEmpty()) return false
        val back = trash.filter { it.clip.id in ids }
        for (e in back) {
            trash.remove(e)
            if (e.clip.imagePath != null && !File(imageDir, e.clip.imagePath!!).exists()) continue
            clips.add(0, e.clip)
        }
        undoIds = emptyList()
        if (back.isEmpty()) {
            lastMsg = "Nothing to undo"
            return false
        }
        save()
        awardEgg("trash_undo")
        lastMsg = "Clip restored"
        return true
    }

    fun restoreTrashEntry(id: String): Boolean {
        val e = trash.firstOrNull { it.clip.id == id } ?: return false
        trash.remove(e)
        if (e.clip.imagePath != null && !File(imageDir, e.clip.imagePath!!).exists()) {
            save()
            lastMsg = "That image file is gone"
            return false
        }
        clips.add(0, e.clip)
        addLog("RESTORED", e.clip)
        save()
        awardEgg("trash_undo")
        lastMsg = "Clip restored"
        return true
    }

    fun purgeTrashEntry(id: String) {
        val e = trash.firstOrNull { it.clip.id == id } ?: return
        if (e.clip.imagePath != null) try { File(imageDir, e.clip.imagePath!!).delete() } catch (_: Throwable) {}
        trash.remove(e)
        save()
        lastMsg = "Deleted for good"
    }

    fun emptyTrash() {
        for (e in trash) if (e.clip.imagePath != null) try { File(imageDir, e.clip.imagePath!!).delete() } catch (_: Throwable) {}
        trash.clear()
        undoIds = emptyList()
        save()
        lastMsg = "Trash emptied"
    }

    // ---------- streak days ----------

    private fun dayKey(ts: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ts))

    private fun noteDay() {
        val k = dayKey(System.currentTimeMillis())
        days[k] = (days[k] ?: 0) + 1
        if (currentStreak() >= 3) awardEgg("streak_3")
    }

    fun currentStreak(): Int {
        var n = 0
        val cal = Calendar.getInstance()
        if ((days[dayKey(cal.timeInMillis)] ?: 0) == 0) cal.add(Calendar.DAY_OF_YEAR, -1)
        while ((days[dayKey(cal.timeInMillis)] ?: 0) > 0) {
            n += 1
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return n
    }

    fun bestStreak(): Int {
        val keys = days.keys.sorted()
        var best = 0
        var run = 0
        var prev: Calendar? = null
        for (k in keys) {
            val cal = Calendar.getInstance()
            try {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(k) ?: continue
                cal.time = d
            } catch (_: Throwable) { continue }
            if (prev != null) {
                val p = prev.clone() as Calendar
                p.add(Calendar.DAY_OF_YEAR, 1)
                run = if (dayKey(p.timeInMillis) == k) run + 1 else 1
            } else run = 1
            if (run > best) best = run
            prev = cal
        }
        return best
    }

    fun activeDays(): Int = days.size

    // ---------- search history, labels, duplicates ----------

    fun addSearch(q: String) {
        val s = q.trim()
        if (s.isBlank()) return
        searchHistory.removeAll { it.equals(s, true) }
        searchHistory.add(0, s)
        while (searchHistory.size > 8) searchHistory.removeAt(searchHistory.size - 1)
        lastClearedSearches.clear()
        save()
        awardEgg("search_history")
    }

    fun clearSearchHistory() {
        lastClearedSearches.clear()
        lastClearedSearches.addAll(searchHistory)
        searchHistory.clear()
        save()
        lastMsg = "Recent searches cleared"
    }

    fun addSavedFilter(q: String): Boolean {
        val s = q.trim()
        if (s.isBlank()) { lastMsg = "Type a search first"; return false }
        savedFilters.removeAll { it.equals(s, true) }
        savedFilters.add(0, s)
        while (savedFilters.size > 10) savedFilters.removeAt(savedFilters.size - 1)
        save()
        awardEgg("saved_filter")
        lastMsg = "Search saved: $s"
        return true
    }

    fun clearSavedFilters() {
        savedFilters.clear()
        save()
        lastMsg = "Saved searches cleared"
    }

    fun addSmartFolder(name: String, query: String, filter: String, dateFilter: Int): Boolean {
        val n = name.trim()
        if (n.isBlank()) { lastMsg = "Type a folder name first"; return false }
        smartFolders.removeAll { it.name.equals(n, true) }
        smartFolders.add(0, SmartFolder(n, query.trim(), filter, dateFilter))
        while (smartFolders.size > 10) smartFolders.removeAt(smartFolders.size - 1)
        save()
        awardEgg("smart_folder")
        lastMsg = "Smart folder saved: $n"
        return true
    }

    fun removeSmartFolder(name: String) {
        smartFolders.removeAll { it.name == name }
        save()
        lastMsg = "Smart folder removed"
    }

    fun addSnippet(name: String, text: String): Boolean {
        val n = name.trim()
        val t = text.trim()
        if (n.isBlank()) { lastMsg = "Type a snippet name first"; return false }
        if (t.isBlank()) { lastMsg = "Type the snippet text first"; return false }
        snippets.removeAll { it.name.equals(n, true) }
        snippets.add(0, Snippet(n, t))
        while (snippets.size > 20) snippets.removeAt(snippets.size - 1)
        save()
        awardEgg("snippet_add")
        lastMsg = "Snippet saved: $n"
        return true
    }

    fun removeSnippet(index: Int) {
        if (index in snippets.indices) {
            snippets.removeAt(index)
            save()
            lastMsg = "Snippet removed"
        }
    }

    fun insertSnippet(clipId: String, index: Int): Boolean {
        val c = find(clipId) ?: return false
        val sn = snippets.getOrNull(index) ?: return false
        if (c.imagePath != null) { lastMsg = "Snippets only go into text clips"; return false }
        if (c.text.contains(sn.text)) { lastMsg = "That snippet is already in this clip"; return false }
        c.text = if (c.text.isBlank()) sn.text else c.text.trimEnd() + "\n" + sn.text
        retype(c)
        addLog("SNIPPET ADDED", c)
        save()
        awardEgg("snippet_use")
        lastMsg = "Snippet inserted"
        return true
    }

    fun addAutoTag(keyword: String, tag: String): Boolean {
        val k = keyword.trim()
        val t = tag.trim().trimStart('#')
        if (k.length < 2) { lastMsg = "Keyword needs 2+ characters"; return false }
        if (t.isBlank()) { lastMsg = "Type a tag first"; return false }
        if (autoTags.any { it.keyword.equals(k, true) && it.tag.equals(t, true) }) { lastMsg = "That rule already exists"; return false }
        autoTags.add(AutoTag(k, t))
        save()
        awardEgg("autotag_rule")
        lastMsg = "Auto-tag rule added"
        return true
    }

    fun removeAutoTag(index: Int) {
        if (index in autoTags.indices) {
            autoTags.removeAt(index)
            save()
            lastMsg = "Auto-tag rule removed"
        }
    }

    private fun applyAutoTags(c: Clip) {
        if (autoTags.isEmpty() || c.text.isBlank()) return
        var changed = false
        for (r in autoTags) {
            if (c.text.contains(r.keyword, ignoreCase = true) && c.tags.none { it.equals(r.tag, true) }) {
                if (c.tags.size < 10) {
                    c.tags = c.tags + r.tag
                    changed = true
                }
            }
        }
        if (changed) {
            incCounter("autotag_hits")
            awardEgg("autotag_hit")
        }
    }

    fun updateClipText(id: String, raw: String): Boolean {
        val c = find(id) ?: return false
        c.text = raw
        retype(c)
        applyAutoTags(c)
        addLog("EDITED", c)
        save()
        awardEgg("edit_text")
        lastMsg = "Text updated"
        return true
    }

    fun restoreSearchHistory(): Boolean {
        if (lastClearedSearches.isEmpty()) return false
        searchHistory.clear()
        searchHistory.addAll(lastClearedSearches.take(8))
        lastClearedSearches.clear()
        save()
        lastMsg = "Recent searches restored"
        return true
    }

    fun setCatColor(name: String, colorIdx: Int) {
        val i = customCats.indexOfFirst { it.name == name }
        if (i >= 0) customCats[i] = customCats[i].copy(colorIdx = colorIdx)
        CatColors.overrides = CatColors.overrides + (name to colorIdx)
        save()
        awardEgg("cat_color")
        lastMsg = "Category colour: " + C.ColorNames[((colorIdx % C.ColorNames.size) + C.ColorNames.size) % C.ColorNames.size]
    }

    fun tagMany(ids: List<String>, raw: String, add: Boolean) {
        val t = raw.trim().trimStart('#')
        if (t.isBlank()) { lastMsg = "Type a tag first"; return }
        var n = 0
        for (id in ids) {
            val c = find(id) ?: continue
            if (add) {
                if (c.tags.none { it.equals(t, true) }) {
                    c.tags = (c.tags + t).take(10)
                    n += 1
                }
            } else {
                val next = c.tags.filter { !it.equals(t, true) }
                if (next.size != c.tags.size) {
                    c.tags = next
                    n += 1
                }
            }
        }
        save()
        if (n > 0) awardEgg("bulk_tag")
        lastMsg = if (add) "Tagged $n clip(s)" else "Removed tag from $n clip(s)"
    }

    fun labelName(i: Int): String = if (i <= 0) "NONE" else C.ColorNames[((i - 1) % C.ColorNames.size + C.ColorNames.size) % C.ColorNames.size]

    fun setLabel(id: String, label: Int) {
        val c = find(id) ?: return
        c.label = label
        save()
        if (label > 0) {
            awardEgg("label_1")
            lastMsg = "Label: " + labelName(label)
        } else {
            lastMsg = "Label cleared"
        }
    }

    private fun phashFor(c: Clip): String {
        if (c.phash.isNotBlank()) return c.phash
        val p = c.imagePath ?: return ""
        val h = try {
            val o = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bmp = BitmapFactory.decodeFile(File(imageDir, p).absolutePath, o)
            if (bmp != null) {
                val hh = ClipUtil.dHash(bmp)
                bmp.recycle()
                hh
            } else ""
        } catch (_: Throwable) { "" }
        if (h.isNotEmpty()) c.phash = h
        return h
    }

    fun duplicateGroups(similar: Boolean = false): List<List<Clip>> {
        val map = LinkedHashMap<String, MutableList<Clip>>()
        val simImages = mutableListOf<Clip>()
        for (c in clips) {
            if (c.hidden && !hiddenUnlocked) continue
            val key = if (similar) {
                when {
                    c.imagePath != null && c.hash.isNotBlank() -> "img:" + c.hash
                    c.imagePath != null -> { simImages.add(c); "" }
                    c.text.isNotBlank() -> {
                        val n = ClipUtil.fuzzyKey(c.text)
                        if (n.length >= 6) "sim:" + n else ""
                    }
                    else -> ""
                }
            } else {
                when {
                    c.imagePath != null && c.hash.isNotBlank() -> "img:" + c.hash
                    c.imagePath == null && c.text.isNotBlank() -> "txt:" + c.text.trim()
                    else -> ""
                }
            }
            if (key.isEmpty()) continue
            map.getOrPut(key) { mutableListOf() }.add(c)
        }
        val groups = mutableListOf<List<Clip>>()
        groups.addAll(map.values.filter { it.size > 1 })
        if (similar && simImages.size > 1) {
            val used = BooleanArray(simImages.size)
            for (i in simImages.indices) {
                if (used[i]) continue
                val gi = phashFor(simImages[i])
                used[i] = true
                if (gi.isEmpty()) continue
                val grp = mutableListOf(simImages[i])
                for (j in i + 1 until simImages.size) {
                    if (used[j]) continue
                    val gj = phashFor(simImages[j])
                    if (gj.isNotEmpty() && ClipUtil.hammingHex(gi, gj) <= 10) {
                        grp.add(simImages[j])
                        used[j] = true
                    }
                }
                if (grp.size > 1) groups.add(grp)
            }
        }
        return groups.sortedByDescending { it.size }
    }

    fun removeDuplicatesInGroup(keepId: String, ids: List<String>): Int {
        var n = 0
        val moved = mutableListOf<String>()
        for (id in ids) {
            if (id == keepId) continue
            val c = find(id) ?: continue
            clips.remove(c)
            if (freshId == id) freshId = null
            moveToTrash(c)
            moved.add(id)
            addLog("DUPLICATE REMOVED", c)
            if (reminders.any { it.clipId == id }) {
                reminders.removeAll { it.clipId == id }
                Reminders.cancel(app, id)
            }
            n++
        }
        if (n > 0) {
            setUndo(moved)
            save()
            awardEgg("dupes_cleaned")
            lastMsg = "Removed $n duplicate(s) - undo available"
        }
        return n
    }

    // ---------- plain exports ----------

    fun exportCsv(): String? {
        return try {
            val sb = StringBuilder()
            sb.append("id,type,category,title,favorite,pinned,hidden,seen,uses,created,source,tags,text\n")
            for (c in clips) {
                if (c.hidden && !hiddenUnlocked) continue
                sb.append(ClipUtil.csv(c.id)).append(',')
                sb.append(ClipUtil.csv(c.type.name)).append(',')
                sb.append(ClipUtil.csv(c.category)).append(',')
                sb.append(ClipUtil.csv(if (c.title.isNotBlank()) c.title else c.displayName())).append(',')
                sb.append(c.favorite).append(',')
                sb.append(c.pinned).append(',')
                sb.append(c.hidden).append(',')
                sb.append(c.seenCount).append(',')
                sb.append(c.useCount).append(',')
                sb.append(ClipUtil.csv(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(c.createdAt)))).append(',')
                sb.append(ClipUtil.csv(c.sourceApp)).append(',')
                sb.append(ClipUtil.csv(c.tags.joinToString(" "))).append(',')
                sb.append(ClipUtil.csv(if (c.imagePath != null) "[image] " + c.text else c.text)).append('\n')
            }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(exportDir, "clipvault-clips-$stamp.csv")
            f.writeText(sb.toString())
            awardEgg("export_csv")
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun exportTxt(): String? {
        return try {
            val sb = StringBuilder()
            for (c in clips) {
                if (c.hidden && !hiddenUnlocked) continue
                sb.append("== ").append(c.displayName()).append(" [").append(c.category).append("] ")
                sb.append(SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date(c.createdAt))).append(" ==\n")
                sb.append(if (c.imagePath != null) "[image clip]" else c.text).append("\n\n")
            }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(exportDir, "clipvault-clips-$stamp.txt")
            f.writeText(sb.toString())
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun exportClipTxt(id: String): String? {
        return try {
            val c = find(id) ?: return null
            val safe = c.displayName().replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(30).ifBlank { "clip" }
            val f = File(exportDir, "clip-$safe.txt")
            f.writeText(if (c.imagePath != null) "[image clip] " + c.text else c.text)
            lastMsg = "Clip exported: " + f.name
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    // ---------- clip actions ----------

    fun find(id: String): Clip? = clips.firstOrNull { it.id == id }

    fun copyClip(id: String): Boolean {
        val c = find(id) ?: return false
        return try {
            val cm = app.getSystemService(ClipboardManager::class.java) ?: return false
            if (c.imagePath != null) {
                val f = File(imageDir, c.imagePath!!)
                val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".files", f)
                val data = ClipData.newUri(app.contentResolver, "Clip Vault", uri)
                cm.setPrimaryClip(data)
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("Clip Vault", c.text))
                lastSelfCopy = c.text
                lastSelfCopyAt = System.currentTimeMillis()
                if (clipClearSec > 0) ClipClear.schedule(app, c.text, clipClearSec) else ClipClear.cancel(app)
            }
            c.useCount += 1
            c.lastUsedAt = System.currentTimeMillis()
            addLog("COPIED OUT", c)
            save()
            val n = incCounter("copy_out")
            awardEgg("first_copy")
            if (n >= 10) awardEgg("copy_10")
            if (n >= 28) awardEgg("copy_28")
            lastMsg = if (c.imagePath == null && clipClearSec > 0) "[SYSTEM] Copied - clears in ${clipClearSec}s" else "[SYSTEM] Copied - paste anywhere"
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun clipboardText(): String {
        return try {
            val cm = app.getSystemService(ClipboardManager::class.java)
            if (cm == null || !cm.hasPrimaryClip()) "" else {
                val d = cm.primaryClip
                val item = if (d != null && d.itemCount > 0) d.getItemAt(0) else null
                val label = d?.description?.label?.toString() ?: ""
                if (label == "Clip Vault") "" else (item?.text?.toString() ?: item?.coerceToText(app)?.toString() ?: "")
            }
        } catch (_: Throwable) { "" }
    }

    fun appendFromClipboard(id: String): Boolean {
        val c = find(id) ?: return false
        val txt = clipboardText()
        if (txt.isBlank()) {
            lastMsg = "Clipboard is empty"
            return false
        }
        if (c.text.contains(txt)) {
            lastMsg = "Already in this clip"
            return false
        }
        c.text = if (c.text.isBlank()) txt else c.text + "\n" + txt
        c.type = ClipUtil.detectType(c.text, false)
        c.useCount += 1
        c.lastUsedAt = System.currentTimeMillis()
        addLog("APPENDED", c)
        save()
        awardEgg("first_append")
        lastMsg = "Appended clipboard text"
        return true
    }

    fun retype(c: Clip) {
        c.type = ClipUtil.detectType(c.text, c.imagePath != null)
    }

    fun toggleFavorite(id: String): Boolean {
        val c = find(id) ?: return false
        c.favorite = !c.favorite
        if (c.favorite) {
            awardEgg("first_fav")
            val n = incCounter("fav")
            if (n >= 5) awardEgg("fav_5")
        }
        save()
        feedback(false)
        return c.favorite
    }

    fun togglePin(id: String): Boolean {
        val c = find(id) ?: return false
        c.pinned = !c.pinned
        if (c.pinned) {
            awardEgg("first_pin")
            val n = incCounter("pin")
            if (n >= 3) awardEgg("pin_3")
        }
        save()
        lastMsg = if (c.pinned) "Pinned to top" else "Unpinned"
        return c.pinned
    }

    fun rename(id: String, name: String): Boolean {
        val c = find(id) ?: return false
        c.title = name.trim()
        save()
        if (c.title.isNotBlank()) {
            awardEgg("first_rename")
            lastMsg = "Renamed to ${c.title}"
        } else {
            lastMsg = "Name cleared"
        }
        return true
    }

    fun setCategory(id: String, cat: String) {
        val c = find(id) ?: return
        c.category = cat
        save()
        lastMsg = "Moved to $cat"
    }

    fun setTags(id: String, raw: String) {
        val c = find(id) ?: return
        val tags = raw.split(",", " ").map { it.trim().trimStart('#') }.filter { it.isNotBlank() }.distinct().take(10)
        c.tags = tags
        save()
        if (tags.isNotEmpty()) {
            val n = incCounter("tags")
            if (n >= 3) awardEgg("tags_3")
        }
        lastMsg = if (tags.isEmpty()) "Tags cleared" else "Tags saved"
    }

    fun toggleHidden(id: String): Boolean {
        val c = find(id) ?: return false
        c.hidden = !c.hidden
        save()
        lastMsg = if (c.hidden) "Hidden - needs the secret PIN" else "No longer hidden"
        return c.hidden
    }

    fun setSensitive(id: String, on: Boolean) {
        val c = find(id) ?: return
        c.sensitive = on
        if (on && c.expiryAt == null) c.expiryAt = System.currentTimeMillis() + 24L * 3600_000L
        if (!on) c.expiryAt = null
        save()
    }

    fun setExpiry(id: String, hours: Long?) {
        val c = find(id) ?: return
        c.expiryAt = if (hours == null || hours <= 0) null else System.currentTimeMillis() + hours * 3600_000L
        save()
    }

    fun deleteClip(id: String) {
        val c = find(id) ?: return
        clips.remove(c)
        if (freshId == id) freshId = null
        moveToTrash(c)
        addLog("DELETED", c)
        if (reminders.any { it.clipId == id }) {
            reminders.removeAll { it.clipId == id }
            Reminders.cancel(app, id)
        }
        setUndo(listOf(c.id))
        save()
        awardEgg("first_delete")
        lastMsg = "Clip moved to trash"
    }

    fun clearAll() {
        val ids = clips.map { it.id }
        for (c in clips.toList()) moveToTrash(c)
        for (r in reminders) Reminders.cancel(app, r.clipId)
        reminders.clear()
        clips.clear()
        freshId = null
        setUndo(ids)
        addLog("CLEARED ALL", null)
        save()
        awardEgg("clear_all")
        lastMsg = "All clips moved to trash"
    }

    fun clearLog() {
        log.clear()
        save()
        awardEgg("log_cleared")
        lastMsg = "Activity log cleared"
    }

    fun sweepExpired(silent: Boolean = false) {
        val now = System.currentTimeMillis()
        val dead = clips.filter { it.expiryAt != null && it.expiryAt!! <= now }
        if (dead.isEmpty()) return
        for (c in dead) {
            if (c.imagePath != null) try { File(imageDir, c.imagePath!!).delete() } catch (_: Throwable) {}
            clips.remove(c)
            addLog("AUTO-DELETED", c)
            if (reminders.any { it.clipId == c.id }) {
                reminders.removeAll { it.clipId == c.id }
                Reminders.cancel(app, c.id)
            }
        }
        save()
        if (!silent) lastMsg = "${dead.size} expired clip(s) removed"
    }

    fun wordOps(id: String, op: String) {
        val c = find(id) ?: return
        c.text = when (op) {
            "UPPER" -> ClipUtil.toUpper(c.text)
            "lower" -> ClipUtil.toLower(c.text)
            "TRIM" -> ClipUtil.trimAll(c.text)
            "NO LINE BREAKS" -> ClipUtil.noLineBreaks(c.text)
            "SQUASH" -> ClipUtil.squash(c.text)
            else -> c.text
        }
        retype(c)
        save()
        awardEgg("first_tool")
        val bit = when (op) { "UPPER" -> 1; "lower" -> 2; "TRIM" -> 4; "NO LINE BREAKS" -> 8; else -> 16 }
        val mask = (counters["tools"] ?: 0) or bit
        counters["tools"] = mask
        if (op == "SQUASH") awardEgg("tool_squash")
        if ((mask and 31) == 31) awardEgg("all_tools")
        lastMsg = when (op) {
            "UPPER" -> "Text uppercased"
            "lower" -> "Text lowercased"
            "TRIM" -> "Text trimmed"
            "NO LINE BREAKS" -> "Line breaks removed"
            else -> "Formatting stripped"
        }
    }

    fun cleanLinkAction(id: String): Boolean {
        val c = find(id) ?: return false
        val cleaned = ClipUtil.cleanLink(c.text.trim())
        if (cleaned == c.text.trim()) {
            lastMsg = "No tracking to clean"
            return false
        }
        c.text = cleaned
        retype(c)
        save()
        awardEgg("first_clean")
        lastMsg = "Link cleaned"
        return true
    }

    // ---------- categories ----------

    fun addCustomCat(name: String, colorIdx: Int): Boolean {
        val n = name.trim()
        if (n.isBlank()) { lastMsg = "Type a category name"; return false }
        if (BUILTIN_CATS.any { it.first.equals(n, true) } || customCats.any { it.name.equals(n, true) }) {
            lastMsg = "That category already exists"
            return false
        }
        customCats.add(CustomCat(n, colorIdx))
        save()
        awardEgg("custom_cat")
        lastMsg = "Category added: $n"
        return true
    }

    fun removeCustomCat(name: String) {
        customCats.removeAll { it.name == name }
        for (c in clips) if (c.category == name) c.category = c.type.category
        save()
        awardEgg("cat_removed")
        lastMsg = "Category removed"
    }

    fun allCategoryNames(): List<String> = BUILTIN_CATS.map { it.first } + customCats.map { it.name }

    // ---------- backup ----------

    private fun deriveKey(pass: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pass.toCharArray(), salt, PBKDF2_ITER, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun exportBackup(password: String): String? {
        return try {
            val root = JSONObject()
            root.put("app", "clipvault")
            root.put("version", 1)
            root.put("createdAt", System.currentTimeMillis())
            val arr = JSONArray()
            for (c in clips) {
                val o = c.toJson()
                if (c.imagePath != null) {
                    val f = File(imageDir, c.imagePath!!)
                    if (f.exists()) o.put("imageB64", android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP))
                }
                arr.put(o)
            }
            root.put("clips", arr)
            val cats = JSONArray()
            for (cc in customCats) cats.put(JSONObject().put("name", cc.name).put("colorIdx", cc.colorIdx))
            root.put("categories", cats)
            val plain = root.toString().toByteArray(Charsets.UTF_8)
            val salt = ByteArray(16).also { token.nextBytes(it) }
            val iv = ByteArray(12).also { token.nextBytes(it) }
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(plain)
            val out = JSONObject()
            out.put("app", "clipvault")
            out.put("version", 1)
            out.put("salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            out.put("iv", android.util.Base64.encodeToString(iv, android.util.Base64.NO_WRAP))
            out.put("ct", android.util.Base64.encodeToString(ct, android.util.Base64.NO_WRAP))
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(exportDir, "clipvault-backup-$stamp.cvault")
            f.writeText(out.toString())
            lastBackupAt = System.currentTimeMillis()
            save()
            awardEgg("export_1")
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun importBackup(raw: String, password: String): Int? {
        return try {
            val outer = JSONObject(raw)
            if (outer.optString("app") != "clipvault") return null
            val salt = android.util.Base64.decode(outer.getString("salt"), android.util.Base64.NO_WRAP)
            val iv = android.util.Base64.decode(outer.getString("iv"), android.util.Base64.NO_WRAP)
            val ct = android.util.Base64.decode(outer.getString("ct"), android.util.Base64.NO_WRAP)
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val plain = String(cipher.doFinal(ct), Charsets.UTF_8)
            val inner = JSONObject(plain)
            var count = 0
            val arr = inner.optJSONArray("clips") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val c = Clip.fromJson(o)
                if (imagePathPresent(o)) {
                    val b64 = o.optString("imageB64", "")
                    if (b64.isNotEmpty()) {
                        val f = File(imageDir, c.imagePath!!)
                        if (!f.exists()) f.writeBytes(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP))
                    }
                }
                val dup = clips.any { it.id == c.id || (c.imagePath == null && it.imagePath == null && it.text == c.text) || (c.imagePath != null && it.hash.isNotEmpty() && it.hash == c.hash) }
                if (!dup) {
                    if (c.imagePath != null && !File(imageDir, c.imagePath!!).exists()) continue
                    clips.add(c)
                    count += 1
                }
            }
            val cats = inner.optJSONArray("categories")
            if (cats != null) {
                for (i in 0 until cats.length()) {
                    val o = cats.getJSONObject(i)
                    val n = o.optString("name")
                    if (n.isNotBlank() && customCats.none { it.name == n } && BUILTIN_CATS.none { it.first == n }) {
                        customCats.add(CustomCat(n, o.optInt("colorIdx", 0)))
                    }
                }
            }
            if (count > 0) awardEgg("import_1")
            save()
            count
        } catch (_: Throwable) {
            null
        }
    }

    private fun imagePathPresent(o: JSONObject): Boolean = o.has("imagePath") && !o.isNull("imagePath") && o.optString("imagePath").isNotEmpty()

    // ---------- full zip bundle (plain, includes image files) ----------

    private fun buildZipBytes(): ByteArray? {
        return try {
            val bos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(bos).use { zos ->
                val root = JSONObject()
                root.put("app", "clipvault")
                root.put("kind", "plain-zip")
                root.put("version", 1)
                root.put("createdAt", System.currentTimeMillis())
                val arr = JSONArray()
                val written = mutableSetOf<String>()
                for (c in clips) {
                    if (c.hidden && !hiddenUnlocked) continue
                    arr.put(c.toJson())
                    val name = c.imagePath
                    if (name != null && name !in written) {
                        val img = File(imageDir, name)
                        if (img.exists()) {
                            written.add(name)
                            zos.putNextEntry(java.util.zip.ZipEntry("images/$name"))
                            img.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                }
                root.put("clips", arr)
                val cats = JSONArray()
                for (cc in customCats) cats.put(JSONObject().put("name", cc.name).put("colorIdx", cc.colorIdx))
                root.put("categories", cats)
                zos.putNextEntry(java.util.zip.ZipEntry("clips.json"))
                zos.write(root.toString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            bos.toByteArray()
        } catch (_: Throwable) {
            null
        }
    }

    fun exportZip(): String? {
        return try {
            val bytes = buildZipBytes() ?: return null
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(exportDir, "clipvault-full-$stamp.zip")
            f.writeBytes(bytes)
            awardEgg("zip_export")
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun exportZipEncrypted(password: String): String? {
        return try {
            val zipBytes = buildZipBytes() ?: return null
            val salt = ByteArray(16).also { token.nextBytes(it) }
            val iv = ByteArray(12).also { token.nextBytes(it) }
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(zipBytes)
            val out = JSONObject()
            out.put("app", "clipvault")
            out.put("kind", "encrypted-zip")
            out.put("version", 1)
            out.put("salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            out.put("iv", android.util.Base64.encodeToString(iv, android.util.Base64.NO_WRAP))
            out.put("ct", android.util.Base64.encodeToString(ct, android.util.Base64.NO_WRAP))
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(exportDir, "clipvault-full-$stamp.cvzip")
            f.writeText(out.toString())
            awardEgg("zip_encrypted")
            lastMsg = "Encrypted zip saved"
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun importEncryptedZip(file: File, password: String, replace: Boolean = false): Int? {
        return try {
            val outer = JSONObject(file.readText())
            if (outer.optString("app") != "clipvault") return null
            val salt = android.util.Base64.decode(outer.getString("salt"), android.util.Base64.NO_WRAP)
            val iv = android.util.Base64.decode(outer.getString("iv"), android.util.Base64.NO_WRAP)
            val ct = android.util.Base64.decode(outer.getString("ct"), android.util.Base64.NO_WRAP)
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ct)
            val tmp = File(app.cacheDir, "cv_import_dec.zip")
            tmp.writeBytes(plain)
            val n = importZip(tmp, replace)
            try { tmp.delete() } catch (_: Throwable) {}
            n
        } catch (_: Throwable) {
            null
        }
    }

    fun importZip(zipFile: File, replace: Boolean = false): Int? {
        return try {
            var count = 0
            var manifest: JSONObject? = null
            java.util.zip.ZipInputStream(zipFile.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val ename = entry.name ?: ""
                    if (ename == "clips.json") {
                        val txt = zis.readBytes().toString(Charsets.UTF_8)
                        if (txt.isNotBlank()) manifest = JSONObject(txt)
                    } else if (ename.startsWith("images/")) {
                        val imgName = ename.removePrefix("images/")
                        if (imgName.isNotBlank() && imgName.endsWith(".jpg") && imgName.none { it == '/' || it == '\\' || it == ':' }) {
                            val out = File(imageDir, imgName)
                            if (!out.exists()) FileOutputStream(out).use { zis.copyTo(it) }
                        }
                    }
                    try { zis.closeEntry() } catch (_: Throwable) {}
                    entry = try { zis.nextEntry } catch (_: Throwable) { null }
                }
            }
            val m = manifest ?: return null
            if (m.optString("app") != "clipvault") return null
            if (replace) {
                for (r in reminders) Reminders.cancel(app, r.clipId)
                reminders.clear()
                for (c in clips.toList()) moveToTrash(c)
                clips.clear()
                freshId = null
                undoIds = emptyList()
                searchHistory.clear()
            }
            val arr = m.optJSONArray("clips") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val c = Clip.fromJson(o)
                if (c.imagePath != null && !File(imageDir, c.imagePath!!).exists()) continue
                val dup = clips.any { it.id == c.id || (c.imagePath == null && it.imagePath == null && it.text == c.text) || (c.imagePath != null && it.hash.isNotEmpty() && it.hash == c.hash) }
                if (!dup) {
                    clips.add(c)
                    count += 1
                }
            }
            val cats = m.optJSONArray("categories")
            if (cats != null) {
                for (i in 0 until cats.length()) {
                    val o = cats.optJSONObject(i) ?: continue
                    val n = o.optString("name")
                    if (n.isNotBlank() && customCats.none { it.name == n } && BUILTIN_CATS.none { it.first == n }) {
                        customCats.add(CustomCat(n, o.optInt("colorIdx", 0)))
                    }
                }
            }
            if (count > 0) awardEgg("import_1")
            save()
            lastMsg = if (replace) "Vault replaced with $count clips" else "Imported $count clips"
            count
        } catch (_: Throwable) {
            null
        }
    }

    // ---------- settings json (no clips, no pin hashes) ----------

    fun exportSettingsJson(): String? {
        return try {
            val root = JSONObject()
            root.put("app", "clipvault-settings")
            root.put("version", 1)
            root.put("createdAt", System.currentTimeMillis())
            val st = JSONObject()
            st.put("watchOn", watchOn)
            st.put("notifyPinned", notifyPinned)
            st.put("feedbackOn", feedbackOn)
            st.put("soundOn", soundOn)
            st.put("idleLockMin", idleLockMin)
            st.put("shakeOn", shakeOn)
            st.put("lockOnLeave", lockOnLeave)
            st.put("biometricOn", biometricOn)
            st.put("sortMode", sortMode)
            st.put("theme", themeIdx)
            st.put("lockDelay", lockDelaySec)
            st.put("backupReminderOn", backupReminderOn)
            st.put("backupDays", backupDays)
            st.put("clipClearSec", clipClearSec)
            st.put("textScaleIdx", textScaleIdx)
            st.put("compactCards", compactCards)
            st.put("imageQualityIdx", imageQualityIdx)
            val ccMap = JSONObject()
            for ((k, v) in CatColors.overrides) ccMap.put(k, v)
            st.put("catColors", ccMap)
            root.put("settings", st)
            val cc = JSONArray()
            for (c in customCats) cc.put(JSONObject().put("name", c.name).put("colorIdx", c.colorIdx))
            root.put("categories", cc)
            val ats = JSONArray()
            for (r in autoTags) ats.put(JSONObject().put("keyword", r.keyword).put("tag", r.tag))
            root.put("autoTags", ats)
            val snp = JSONArray()
            for (sn in snippets) snp.put(JSONObject().put("name", sn.name).put("text", sn.text))
            root.put("snippets", snp)
            val sfo = JSONArray()
            for (f in smartFolders) sfo.put(JSONObject().put("name", f.name).put("query", f.query).put("filter", f.filter).put("dateFilter", f.dateFilter))
            root.put("smartFolders", sfo)
            val sv = JSONArray()
            for (q in savedFilters) sv.put(q)
            root.put("savedFilters", sv)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val f = File(exportDir, "clipvault-settings-$stamp.json")
            f.writeText(root.toString())
            awardEgg("settings_export")
            lastMsg = "Settings exported"
            f.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun importSettingsJson(raw: String): Boolean {
        return try {
            val root = JSONObject(raw)
            if (root.optString("app") != "clipvault-settings") return false
            val st = root.optJSONObject("settings")
            if (st != null) {
                if (st.has("watchOn")) watchOn = st.optBoolean("watchOn", watchOn)
                if (st.has("notifyPinned")) notifyPinned = st.optBoolean("notifyPinned", notifyPinned)
                if (st.has("feedbackOn")) feedbackOn = st.optBoolean("feedbackOn", feedbackOn)
                if (st.has("soundOn")) soundOn = st.optBoolean("soundOn", soundOn)
                if (st.has("idleLockMin")) idleLockMin = st.optInt("idleLockMin", idleLockMin).coerceIn(0, 60)
                if (st.has("shakeOn")) shakeOn = st.optBoolean("shakeOn", shakeOn)
                if (st.has("lockOnLeave")) lockOnLeave = st.optBoolean("lockOnLeave", lockOnLeave)
                if (st.has("biometricOn")) biometricOn = st.optBoolean("biometricOn", biometricOn)
                if (st.has("sortMode")) sortMode = st.optInt("sortMode", sortMode)
                if (st.has("theme")) themeIdx = st.optInt("theme", themeIdx)
                if (st.has("lockDelay")) lockDelaySec = st.optInt("lockDelay", lockDelaySec)
                if (st.has("backupReminderOn")) backupReminderOn = st.optBoolean("backupReminderOn", backupReminderOn)
                if (st.has("backupDays")) backupDays = st.optInt("backupDays", backupDays).coerceIn(1, 90)
                if (st.has("clipClearSec")) clipClearSec = st.optInt("clipClearSec", clipClearSec)
                if (st.has("textScaleIdx")) textScaleIdx = st.optInt("textScaleIdx", textScaleIdx).coerceIn(0, 2)
                if (st.has("compactCards")) compactCards = st.optBoolean("compactCards", compactCards)
                if (st.has("imageQualityIdx")) imageQualityIdx = st.optInt("imageQualityIdx", imageQualityIdx).coerceIn(0, 2)
                val ccMap = st.optJSONObject("catColors")
                if (ccMap != null) {
                    val m = mutableMapOf<String, Int>()
                    for (k in ccMap.keys()) m[k] = ccMap.optInt(k, 0)
                    CatColors.overrides = m
                }
            }
            root.optJSONArray("categories")?.let { arr ->
                customCats.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val n = o.optString("name")
                    if (n.isNotBlank() && BUILTIN_CATS.none { it.first == n }) customCats.add(CustomCat(n, o.optInt("colorIdx", 0)))
                }
            }
            root.optJSONArray("autoTags")?.let { arr ->
                autoTags.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val k = o.optString("keyword")
                    val t = o.optString("tag")
                    if (k.isNotBlank() && t.isNotBlank()) autoTags.add(AutoTag(k, t))
                }
            }
            root.optJSONArray("snippets")?.let { arr ->
                snippets.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val n = o.optString("name")
                    val t = o.optString("text")
                    if (n.isNotBlank() && t.isNotBlank()) snippets.add(Snippet(n, t))
                }
            }
            root.optJSONArray("smartFolders")?.let { arr ->
                smartFolders.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val n = o.optString("name")
                    if (n.isNotBlank()) smartFolders.add(SmartFolder(n, o.optString("query", ""), o.optString("filter", "ALL"), o.optInt("dateFilter", 0)))
                }
            }
            root.optJSONArray("savedFilters")?.let { arr ->
                savedFilters.clear()
                for (i in 0 until arr.length()) {
                    val q = arr.optString(i)
                    if (q.isNotBlank()) savedFilters.add(q)
                }
            }
            C.applyTheme(themeIdx)
            WatcherCtl.sync(app)
            save()
            awardEgg("settings_import")
            lastMsg = "Settings imported"
            true
        } catch (_: Throwable) {
            false
        }
    }

    // ---------- eggs ----------

    fun incCounter(key: String): Int {
        val n = (counters[key] ?: 0) + 1
        counters[key] = n
        return n
    }

    fun counter(key: String): Int = counters[key] ?: 0

    fun awardEgg(id: String) {
        if (eggsFound.containsKey(id)) return
        val egg = Eggs.byId(id) ?: return
        eggsFound[id] = System.currentTimeMillis()
        eggFxTitle = egg.name
        eggFxSub = Eggs.reaction(id)
        eggFxTick += 1
        confettiTick += 1
        lastMsg = "\uD83E\uDD5A ${eggsFound.size}/${Eggs.total()} eggs found"
        feedback(true)
        val found = eggsFound.size
        if (found >= 3) awardEgg("egg_3_found")
        if (found >= 10) awardEgg("egg_10_found")
        if (found >= 28) awardEgg("egg_28_found")
        if (found >= 50) awardEgg("egg_50_found")
        if (found >= 100) awardEgg("egg_100_found")
        if (eggsFound.size >= Eggs.total()) awardEgg("egg_all_found")
        save()
    }

    fun checkDateEggs() {
        val cal = Calendar.getInstance()
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        if (month == 8 && day == 28) awardEgg("date_birthday")
        if (dow == Calendar.FRIDAY) awardEgg("date_friday")
        if (month == 1 && day == 1) awardEgg("date_newyear")
        if (day == 28) awardEgg("date_28")
        if (hour in 0..4) awardEgg("date_midnight")
        if (hour == 10 && minute == 10) awardEgg("date_1010")
        if (hour == 3) awardEgg("date_3am")
        if (dow == Calendar.SATURDAY) awardEgg("date_weekend")
        if (day == 1) awardEgg("date_first_day")
        if (month == 7) awardEgg("date_summer")
    }
}
