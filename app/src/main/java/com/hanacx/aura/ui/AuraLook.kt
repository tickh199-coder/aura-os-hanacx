package com.hanacx.aura.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Rotary-knob cap looks (cap dark, cap light, rim). */
enum class KnobStyle(val label: String, val dark: Color, val light: Color, val rim: Color?) {
    MATTE("ดำด้าน", Color(0xFF101014), Color(0xFF3A3A40), null),
    ALUMINUM("อะลูมิเนียม", Color(0xFF7D8087), Color(0xFFD7DAE0), Color(0xFFEFF1F5)),
    BRASS("ทองเหลือง", Color(0xFF6B4A12), Color(0xFFE2B253), Color(0xFFFFD98A)),
    COPPER("ทองแดง", Color(0xFF5A2A1A), Color(0xFFD27A55), Color(0xFFFFB391)),
    GLASS("กระจกฟ้า", Color(0xFF0E2A3A), Color(0xFF4FA8D6), Color(0xFF9BE3FF));
}

/** App-wide appearance options beyond the theme (music reactive, knob style, glow). Persisted. */
object AuraLook {
    private const val P = "hx_look"
    var coverAccent by mutableStateOf(false)      // accent follows the playing cover
    var reactive by mutableStateOf(true)          // background light reacts to the music
    var pulse by mutableIntStateOf(60)            // 0..100 reactive strength
    var knobStyle by mutableStateOf(KnobStyle.MATTE)
    var knobGlow by mutableFloatStateOf(1f)       // 0..1.5 arc glow strength
    var auroraSpeed by mutableIntStateOf(100)      // 0..250 % flow speed of the aurora
    var skin by mutableStateOf("")                // last skin preset chip (cosmetic label)

    fun load(c: Context) {
        val p = c.getSharedPreferences(P, Context.MODE_PRIVATE)
        coverAccent = p.getBoolean("ca", false); reactive = p.getBoolean("re", true)
        pulse = p.getInt("pu", 60).coerceIn(0, 100)
        knobStyle = KnobStyle.entries.firstOrNull { it.name == p.getString("ks", "") } ?: KnobStyle.MATTE
        knobGlow = p.getFloat("kg", 1f).coerceIn(0f, 1.5f); skin = p.getString("sk", "") ?: ""; auroraSpeed = p.getInt("as", 100).coerceIn(0, 250)
    }
    fun save(c: Context) {
        c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putBoolean("ca", coverAccent).putBoolean("re", reactive)
            .putInt("pu", pulse).putString("ks", knobStyle.name).putFloat("kg", knobGlow).putString("sk", skin).putInt("as", auroraSpeed).apply()
    }
    fun reset(c: Context) { coverAccent = false; reactive = true; pulse = 60; knobStyle = KnobStyle.MATTE; knobGlow = 1f; skin = ""; auroraSpeed = 100; save(c) }
}
