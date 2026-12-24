package com.ace.clipvault

import android.graphics.Color as AColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

// Solo Leveling "System" palette with four theme variants: SYSTEM (cyan), MONARCH (gold), SHADOW (violet), CRIMSON (red).
object C {
    val ThemeNames = listOf("SYSTEM", "MONARCH", "SHADOW", "CRIMSON")

    var themeIdx by mutableStateOf(0)

    var Bg by mutableStateOf(Color(0xFF04070F))
    var Bg2 by mutableStateOf(Color(0xFF0A1122))
    var Card by mutableStateOf(Color(0xFF0A1A33))
    var Card2 by mutableStateOf(Color(0xFF0E2445))
    var Border by mutableStateOf(Color(0xFF1E4E7A))
    var Emerald by mutableStateOf(Color(0xFF0EA5E9))
    var Mint by mutableStateOf(Color(0xFF22D3EE))
    var Glow by mutableStateOf(Color(0xFF38BDF8))
    var Gold by mutableStateOf(Color(0xFFF4C95D))
    var Text by mutableStateOf(Color(0xFFEAF4FF))
    var Muted by mutableStateOf(Color(0xFF8CA3BF))
    var Dim by mutableStateOf(Color(0xFF4B6584))
    var Ink by mutableStateOf(Color(0xFF02141C))

    val Danger = Color(0xFFEF4444)
    val Orange = Color(0xFFFB923C)
    val Blue = Color(0xFF3B82F6)
    val Cyan = Color(0xFF22D3EE)
    val Violet = Color(0xFF8B5CF6)
    val Pink = Color(0xFFEC4899)
    val Lime = Color(0xFFA3E635)
    val Serif = FontFamily.Serif

    val AppColors = listOf(
        Color(0xFF0EA5E9), Color(0xFFF4C95D), Color(0xFF3B82F6), Color(0xFF22D3EE),
        Color(0xFF8B5CF6), Color(0xFFFB923C), Color(0xFFEC4899), Color(0xFFA3E635)
    )
    val ColorNames = listOf("SKY", "GOLD", "BLUE", "CYAN", "VIOLET", "ORANGE", "PINK", "LIME")

    val Ranks = listOf("E", "D", "C", "B", "A", "S")

    fun byIdx(i: Int): Color = AppColors[((i % AppColors.size) + AppColors.size) % AppColors.size]

    fun hex(h: String): Color = try {
        Color(AColor.parseColor(h))
    } catch (_: Throwable) {
        Emerald
    }

    private fun paint(
        bg: Long, bg2: Long, card: Long, card2: Long, border: Long, emerald: Long,
        mint: Long, glow: Long, gold: Long, text: Long, muted: Long, dim: Long, ink: Long
    ) {
        Bg = Color(bg)
        Bg2 = Color(bg2)
        Card = Color(card)
        Card2 = Color(card2)
        Border = Color(border)
        Emerald = Color(emerald)
        Mint = Color(mint)
        Glow = Color(glow)
        Gold = Color(gold)
        Text = Color(text)
        Muted = Color(muted)
        Dim = Color(dim)
        Ink = Color(ink)
    }

    fun applyTheme(idx: Int) {
        val i = ((idx % 4) + 4) % 4
        themeIdx = i
        when (i) {
            0 -> paint(
                0xFF04070F, 0xFF0A1122, 0xFF0A1A33, 0xFF0E2445, 0xFF1E4E7A, 0xFF0EA5E9,
                0xFF22D3EE, 0xFF38BDF8, 0xFFF4C95D, 0xFFEAF4FF, 0xFF8CA3BF, 0xFF4B6584, 0xFF02141C
            )
            1 -> paint(
                0xFF070502, 0xFF0F0A03, 0xFF1A1408, 0xFF261C0B, 0xFF5A4720, 0xFFC9971F,
                0xFFF4C95D, 0xFFFFE08A, 0xFFFFD166, 0xFFFDF6E3, 0xFFB8A57A, 0xFF6E5C38, 0xFF1C1203
            )
            2 -> paint(
                0xFF08040F, 0xFF120A22, 0xFF170F2E, 0xFF221640, 0xFF4C2E8A, 0xFF7C3AED,
                0xFFA78BFA, 0xFFC4B5FD, 0xFFF4C95D, 0xFFF1EBFF, 0xFFA99BC9, 0xFF6B5B8F, 0xFF0C0620
            )
            else -> paint(
                0xFF0F0404, 0xFF1C0808, 0xFF260C0C, 0xFF331313, 0xFF6E2A2A, 0xFFDC2626,
                0xFFF87171, 0xFFFCA5A5, 0xFFF4C95D, 0xFFFFEDED, 0xFFC79B9B, 0xFF7A5252, 0xFF1E0505
            )
        }
    }
}

object CatColors {
    var overrides: Map<String, Int> = emptyMap()

    fun colorOf(name: String, custom: List<CustomCat>): Color {
        overrides[name]?.let { return C.byIdx(it) }
        val builtin = when (name) {
            "Links" -> C.Blue
            "Codes" -> C.Gold
            "Images" -> C.Violet
            "Text" -> C.Cyan
            "Numbers" -> C.Emerald
            "Contacts" -> C.Pink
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
            "Contacts" -> "A"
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
    "Numbers" to "NUMBERS",
    "Contacts" to "CONTACTS"
)

fun builtinLabel(name: String): String = BUILTIN_CATS.firstOrNull { it.first == name }?.second ?: name.uppercase()

fun builtinFull(name: String): String = when (name) {
    "Links" -> "Links"
    "Codes" -> "Codes & passwords"
    "Images" -> "Images"
    "Text" -> "Text & notes"
    "Numbers" -> "Numbers & addresses"
    "Contacts" -> "Emails & contacts"
    else -> name
}
