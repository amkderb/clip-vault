package com.ace.clipvault

import android.graphics.Color as AColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

// Solo Leveling "System" palette: dark ink/navy, glowing cyan-blue windows, gold accents.
object C {
    val Bg = Color(0xFF04070F)
    val Bg2 = Color(0xFF0A1122)
    val Card = Color(0xFF0A1A33)
    val Card2 = Color(0xFF0E2445)
    val Border = Color(0xFF1E4E7A)
    val Emerald = Color(0xFF0EA5E9)
    val Mint = Color(0xFF22D3EE)
    val Glow = Color(0xFF38BDF8)
    val Gold = Color(0xFFF4C95D)
    val Text = Color(0xFFEAF4FF)
    val Muted = Color(0xFF8CA3BF)
    val Dim = Color(0xFF4B6584)
    val Danger = Color(0xFFEF4444)
    val Orange = Color(0xFFFB923C)
    val Blue = Color(0xFF3B82F6)
    val Cyan = Color(0xFF22D3EE)
    val Violet = Color(0xFF8B5CF6)
    val Pink = Color(0xFFEC4899)
    val Lime = Color(0xFFA3E635)
    val Ink = Color(0xFF02141C)
    val Serif = FontFamily.Serif

    val AppColors = listOf(Emerald, Gold, Blue, Cyan, Violet, Orange, Pink, Lime)
    val ColorNames = listOf("SKY", "GOLD", "BLUE", "CYAN", "VIOLET", "ORANGE", "PINK", "LIME")

    val Ranks = listOf("E", "D", "C", "B", "A", "S")

    fun byIdx(i: Int): Color = AppColors[((i % AppColors.size) + AppColors.size) % AppColors.size]

    fun hex(h: String): Color = try {
        Color(AColor.parseColor(h))
    } catch (_: Throwable) {
        Emerald
    }
}

object CatColors {
    fun colorOf(name: String, custom: List<CustomCat>): Color {
        val builtin = when (name) {
            "Links" -> C.Blue
            "Codes" -> C.Gold
            "Images" -> C.Violet
            "Text" -> C.Cyan
            "Numbers" -> C.Emerald
            else -> null
        }
        if (builtin != null) return builtin
        val c = custom.firstOrNull { it.name == name }
        return if (c != null) C.byIdx(c.colorIdx) else C.Muted
    }

    fun rankOf(name: String, custom: List<CustomCat>): String {
        return when (name) {
            "Text" -> "E"
            "Images" -> "D"
            "Numbers" -> "C"
            "Links" -> "B"
            "Codes" -> "S"
            else -> {
                val c = custom.firstOrNull { it.name == name }
                val idx = if (c != null) c.colorIdx else 0
                C.Ranks[idx % C.Ranks.size]
            }
        }
    }
}

val BUILTIN_CATS = listOf(
    "Links" to "LINKS",
    "Codes" to "CODES",
    "Images" to "IMAGES",
    "Text" to "TEXT",
    "Numbers" to "NUMBERS"
)

fun builtinLabel(name: String): String = BUILTIN_CATS.firstOrNull { it.first == name }?.second ?: name.uppercase()

fun builtinFull(name: String): String = when (name) {
    "Links" -> "Links"
    "Codes" -> "Codes & passwords"
    "Images" -> "Images"
    "Text" -> "Text & notes"
    "Numbers" -> "Numbers & addresses"
    else -> name
}
