package com.strictfocus

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colors of the sky and the hills, two that run into each other, and the sun that also colors the buttons. By day, and at dusk. */
enum class Blend(val label: String, val text: String, private val day: LongArray, private val dusk: LongArray, private val dayWidget: Int, private val duskWidget: Int) {
    Mist(
        "Morning mist", "blue to lilac", longArrayOf(0xFFD9E7FF, 0xFFF5E6FF, 0xFFC9D9FB, 0xFFE0CFF7, 0xFFFFD98A), longArrayOf(0xFF262A50, 0xFF382A52, 0xFF363C6C, 0xFF4D3C6E, 0xFFFFD98A),
        R.drawable.widget_mist_light, R.drawable.widget_mist_dark
    ),
    Peach(
        "Peach cream", "peach to vanilla", longArrayOf(0xFFFFDFCF, 0xFFFFF7DC, 0xFFFBCBBB, 0xFFFBE6B4, 0xFFFFB98A), longArrayOf(0xFF4A2F3C, 0xFF3E3548, 0xFF65434F, 0xFF584A5E, 0xFFFFC39A),
        R.drawable.widget_peach_light, R.drawable.widget_peach_dark
    ),
    Mint(
        "Mint breeze", "mint to sky blue", longArrayOf(0xFFD3F5E5, 0xFFDDEBFF, 0xFFB8E7D2, 0xFFC2D8F9, 0xFFFFE08F), longArrayOf(0xFF1B3A3E, 0xFF252F52, 0xFF285350, 0xFF35426E, 0xFFFFE3A0),
        R.drawable.widget_mint_light, R.drawable.widget_mint_dark
    ),
    Candy(
        "Cotton candy", "pink to blue", longArrayOf(0xFFFFDAE9, 0xFFDCE7FF, 0xFFF8C2DA, 0xFFC5D4FA, 0xFFFFC6A6), longArrayOf(0xFF44294A, 0xFF272C55, 0xFF5F3B62, 0xFF383F74, 0xFFFFCBAE),
        R.drawable.widget_candy_light, R.drawable.widget_candy_dark
    ),
    Honey(
        "Lavender honey", "lavender to honey", longArrayOf(0xFFE5DCFF, 0xFFFFF1D3, 0xFFD0C3F6, 0xFFFBDDAC, 0xFFFFCB80), longArrayOf(0xFF2F2856, 0xFF44334A, 0xFF433A74, 0xFF5E4B5E, 0xFFFFD08C),
        R.drawable.widget_honey_light, R.drawable.widget_honey_dark
    ),
    Sea(
        "Sea glass", "aqua to soft lime", longArrayOf(0xFFCFF2F4, 0xFFF5FADD, 0xFFB0DFE2, 0xFFDDEDB6, 0xFFFFE08C), longArrayOf(0xFF19394A, 0xFF2B3D3F, 0xFF265162, 0xFF3F5652, 0xFFFFE39C),
        R.drawable.widget_sea_light, R.drawable.widget_sea_dark
    ),
    Rose(
        "Rose dawn", "rose to lavender", longArrayOf(0xFFFFD8D3, 0xFFE9DFFF, 0xFFF9BFBF, 0xFFD2C5F5, 0xFFFFB59C), longArrayOf(0xFF462A44, 0xFF2F2A54, 0xFF613C58, 0xFF433C72, 0xFFFFBCA6),
        R.drawable.widget_rose_light, R.drawable.widget_rose_dark
    ),
    Lemon(
        "Lemon sky", "lemon to light blue", longArrayOf(0xFFFFF4C2, 0xFFD6EEFF, 0xFFFBE6A0, 0xFFBCDCF6, 0xFFFFD36E), longArrayOf(0xFF3A3349, 0xFF203350, 0xFF504864, 0xFF2F4A6C, 0xFFFFDA84),
        R.drawable.widget_lemon_light, R.drawable.widget_lemon_dark
    ),
    /** One color for the whole sky, as before there were blends. */
    Plain("Plain", "one color, no blend", longArrayOf(), longArrayOf(), R.drawable.widget_light, R.drawable.widget_dark);

    fun widget(isDark: Boolean) = if (isDark) duskWidget else dayWidget

    /** Its own sky, in the morning; null for the plain one. */
    internal fun sky(isDark: Boolean): Sky? {
        val (air, airTo, hill, hillTo, sun) = (if (isDark) dusk else day).takeIf { it.isNotEmpty() }?.map { Color(it) } ?: return null
        val way = lerp(lerp(hill, hillTo, 0.5f), if (isDark) Color.White else mutedColor(false), 0.22f)
        return Sky(air, hill, way, sun, airTo, hillTo)
    }

    companion object {
        /** The chosen one. A change shows everywhere at once. */
        var now by mutableStateOf(Mist)
            private set

        private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_preferences", Context.MODE_PRIVATE)
        fun init(context: Context) {
            now = entries.find { it.name == prefs(context).getString("blend", null) } ?: Mist
        }

        fun choose(context: Context, blend: Blend) {
            now = blend
            prefs(context).edit().putString("blend", blend.name).apply()
        }
    }
}

/** All blends as small pictures; a tap shows it everywhere. */
@Composable
internal fun BlendChoice(isDark: Boolean, onChoose: (Blend) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    FieldLabel(isDark, "Colors")
    BoxWithConstraints {
        val columns = if (maxWidth / LocalDensity.current.fontScale < 280.dp) 2 else 3
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Blend.entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { blend -> BlendTile(isDark, blend, blend == Blend.now, Modifier.weight(1f)) { onChoose(blend) } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun BlendTile(isDark: Boolean, blend: Blend, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(ButtonShape).selectable(on, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = "${blend.label}, ${blend.text}" },
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)
) {
    val sky = skyOf(isDark, Hour.Morning, blend)
    val ground = surfaceColor(isDark)
    Canvas(
        Modifier.fillMaxWidth().height(66.dp).clip(ButtonShape)
            .border(if (on) 2.dp else 1.dp, if (on) mainTextColor(isDark) else lineColor(isDark), ButtonShape)
    ) {
        air(sky)
        drawCircle(sky.sun, 10.dp.toPx(), Offset(size.width * 0.7f, 23.dp.toPx()))
        land(sky, ground, size.height * 0.98f, 0.62.dp.toPx())
    }
    Text(
        blend.label, color = if (on) mainTextColor(isDark) else mutedColor(isDark), fontSize = 12.sp, fontWeight = if (on) LabelWeight else null, fontFamily = UiFont,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { }
    )
}
