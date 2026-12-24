package com.ace.clipvault

import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ClipType(val label: String, val glyph: String, val colorIdx: Int, val category: String) {
    LINK("Link", "\u2197", 2, "Links"),
    CODE("Code", "\u2731", 1, "Codes"),
    IMAGE("Image", "\u25A3", 4, "Images"),
    TEXT("Text", "\u2261", 0, "Text"),
    NUMBER("Number", "\u2116", 3, "Numbers"),
    ADDRESS("Address", "\u2302", 5, "Numbers"),
    EMAIL("Email", "\u2709", 6, "Contacts"),
    IBAN("IBAN", "\u25A4", 3, "Numbers")
}

data class Clip(
    val id: String,
    var text: String,
    var imagePath: String? = null,
    var type: ClipType = ClipType.TEXT,
    var category: String = "Text",
    var tags: List<String> = emptyList(),
    var title: String = "",
    var favorite: Boolean = false,
    var pinned: Boolean = false,
    var hidden: Boolean = false,
    var sensitive: Boolean = false,
    var expiryAt: Long? = null,
    var createdAt: Long = System.currentTimeMillis(),
    var sourceApp: String = "",
    var lastUsedAt: Long? = null,
    var useCount: Int = 0,
    var seenCount: Int = 1,
    var hash: String = "",
    var phash: String = "",
    var label: Int = 0
) {
    fun displayName(): String {
        if (title.isNotBlank()) return title
        val base = when {
            imagePath != null -> if (text.isNotBlank()) text else "Image clip"
            else -> text.replace("\n", " ").trim()
        }
        return if (base.length > 44) base.take(44).trimEnd() + "\u2026" else base
    }

    fun preview(): String = text.replace("\n", " ").trim()

    fun isMaskedNow(): Boolean = (sensitive || ClipUtil.looksSensitive(text)) && imagePath == null && text.isNotBlank()

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("text", text)
        if (imagePath != null) o.put("imagePath", imagePath)
        o.put("type", type.name)
        o.put("category", category)
        o.put("tags", JSONArray(tags))
        o.put("title", title)
        o.put("favorite", favorite)
        o.put("pinned", pinned)
        o.put("hidden", hidden)
        o.put("sensitive", sensitive)
        if (expiryAt != null) o.put("expiryAt", expiryAt)
        o.put("createdAt", createdAt)
        o.put("sourceApp", sourceApp)
        if (lastUsedAt != null) o.put("lastUsedAt", lastUsedAt)
        o.put("useCount", useCount)
        o.put("seenCount", seenCount)
        o.put("hash", hash)
        if (phash.isNotEmpty()) o.put("phash", phash)
        o.put("label", label)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): Clip {
            val tags = mutableListOf<String>()
            val arr = o.optJSONArray("tags")
            if (arr != null) for (i in 0 until arr.length()) tags.add(arr.optString(i))
            val type = try { ClipType.valueOf(o.optString("type", "TEXT")) } catch (_: Throwable) { ClipType.TEXT }
            return Clip(
                id = o.optString("id"),
                text = o.optString("text", ""),
                imagePath = if (o.has("imagePath") && !o.isNull("imagePath")) o.optString("imagePath") else null,
                type = type,
                category = o.optString("category", type.category),
                tags = tags,
                title = o.optString("title", ""),
                favorite = o.optBoolean("favorite", false),
                pinned = o.optBoolean("pinned", false),
                hidden = o.optBoolean("hidden", false),
                sensitive = o.optBoolean("sensitive", false),
                expiryAt = if (o.has("expiryAt") && !o.isNull("expiryAt")) o.optLong("expiryAt") else null,
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                sourceApp = o.optString("sourceApp", ""),
                lastUsedAt = if (o.has("lastUsedAt") && !o.isNull("lastUsedAt")) o.optLong("lastUsedAt") else null,
                useCount = o.optInt("useCount", 0),
                seenCount = o.optInt("seenCount", 1),
                hash = o.optString("hash", ""),
                phash = o.optString("phash", ""),
                label = o.optInt("label", 0)
            )
        }
    }
}

object ClipUtil {
    private val URL_RE = Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE)
    private val PHONE_RE = Regex("^\\+?[\\d\\s()\\-]{7,18}$")
    private val ADDRESS_RE = Regex("(?i).*\\b(street|st\\.|road|rd\\.|ave|avenue|building|floor|apt|giza|cairo|alexandria|lane|blvd)\\b.*")
    private val EMAIL_RE = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val EMAIL_ONLY_RE = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
    private val IBAN_RE = Regex("^[A-Za-z]{2}\\d{2}[A-Za-z0-9]{10,30}$")

    fun firstEmail(text: String): String? = EMAIL_RE.find(text)?.value

    fun isPhoneLike(text: String): Boolean {
        val t = text.trim()
        return t.length in 7..18 && PHONE_RE.matches(t) && t.any { it.isDigit() }
    }

    fun phoneDigits(text: String): String = text.filter { it.isDigit() || it == '+' }.take(16)

    fun csv(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

    fun looksSensitive(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 80) return false
        if (Regex("(password|passcode|otp|one[- ]time|secret|token|api[_-]?key|pin[: ])", RegexOption.IGNORE_CASE).containsMatchIn(t)) return true
        if (URL_RE.matches(t)) return false
        if (t.contains(' ') || t.contains('\n')) return false
        if (Regex("^\\d{4,8}$").matches(t)) return true
        val hasDigit = t.any { it.isDigit() }
        val hasLetter = t.any { it.isLetter() }
        if (hasDigit && hasLetter && t.length in 5..40) return true
        return false
    }

    fun detectType(text: String, isImage: Boolean): ClipType {
        if (isImage) return ClipType.IMAGE
        val t = text.trim()
        if (t.isEmpty()) return ClipType.TEXT
        if (URL_RE.matches(t) || t.startsWith("http://") || t.startsWith("https://") || t.startsWith("www.")) return ClipType.LINK
        if (EMAIL_ONLY_RE.matches(t)) return ClipType.EMAIL
        if (IBAN_RE.matches(t.replace(" ", ""))) return ClipType.IBAN
        if (looksSensitive(t)) return ClipType.CODE
        if (PHONE_RE.matches(t) && t.any { it.isDigit() }) return ClipType.NUMBER
        if (ADDRESS_RE.matches(t) && t.any { it.isDigit() }) return ClipType.ADDRESS
        return ClipType.TEXT
    }

    fun cleanLink(url: String): String {
        return try {
            val u = Uri.parse(url)
            val drop = setOf(
                "fbclid", "gclid", "igshid", "si", "ref", "ref_src", "ref_url",
                "mc_cid", "mc_eid", "_hsenc", "_hsmi", "yclid", "msclkid", "mkt_tok"
            )
            val b = u.buildUpon().clearQuery()
            val names = u.queryParameterNames
            for (n in names) {
                val ln = n.lowercase()
                if (ln.startsWith("utm_") || drop.contains(ln)) continue
                for (v in u.getQueryParameters(n)) b.appendQueryParameter(n, v)
            }
            b.build().toString()
        } catch (_: Throwable) {
            url
        }
    }

    fun fuzzyKey(text: String): String {
        val t = text.trim().lowercase()
        val cleaned = t.replace(Regex("^https?://(www\\.)?"), "").substringBefore('?').substringBefore('#')
        return cleaned.replace(Regex("[^\\p{L}\\p{N}]+"), "")
    }

    fun wordCount(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    fun toUpper(text: String): String = text.uppercase()
    fun toLower(text: String): String = text.lowercase()
    fun trimAll(text: String): String = text.trim()
    fun noLineBreaks(text: String): String = text.replace(Regex("[\\r\\n]+"), " ").replace(Regex("\\s{2,}"), " ").trim()
    fun squash(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    fun timeAgo(ts: Long): String {
        val d = System.currentTimeMillis() - ts
        if (d < 0) return "now"
        val min = d / 60000
        if (min < 1) return "just now"
        if (min < 60) return "${min}m ago"
        val h = min / 60
        if (h < 24) return "${h}h ago"
        val days = h / 24
        if (days < 7) return "${days}d ago"
        return SimpleDateFormat("d MMM", Locale.US).format(Date(ts))
    }

    fun timeLeft(expiryAt: Long): String {
        val d = expiryAt - System.currentTimeMillis()
        if (d <= 0) return "now"
        val min = d / 60000
        if (min < 60) return "${min}m"
        val h = min / 60
        if (h < 24) return "${h}h"
        return "${h / 24}d ${h % 24}h"
    }

    fun fullDate(ts: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date(ts))

    fun shortDate(ts: Long): String = SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(ts))

    fun md5(b: ByteArray): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(b).joinToString("") { "%02x".format(it) }
    }

    fun sha256(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // 64-bit difference hash for finding near-identical images
    fun dHash(bmp: Bitmap): String {
        return try {
            val small = Bitmap.createScaledBitmap(bmp, 9, 8, true)
            val bits = StringBuilder()
            for (y in 0 until 8) {
                val row = IntArray(9)
                small.getPixels(row, 0, 9, 0, y, 9, 1)
                for (x in 0 until 8) {
                    val g1 = gray(row[x])
                    val g2 = gray(row[x + 1])
                    bits.append(if (g2 > g1) '1' else '0')
                }
            }
            if (small !== bmp) small.recycle()
            val out = StringBuilder()
            for (i in 0 until 16) {
                var v = 0
                for (j in 0 until 4) {
                    v = v shl 1
                    if (bits[i * 4 + j] == '1') v = v or 1
                }
                out.append(Integer.toHexString(v))
            }
            out.toString()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun gray(px: Int): Int {
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    fun hammingHex(a: String, b: String): Int {
        if (a.length != b.length || a.isEmpty()) return 64
        var d = 0
        for (i in a.indices) {
            val x = Character.digit(a[i], 16)
            val y = Character.digit(b[i], 16)
            if (x < 0 || y < 0) return 64
            var z = x xor y
            while (z != 0) {
                d += z and 1
                z = z shr 1
            }
        }
        return d
    }
}
