package com.hanacx.aura.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Rotary-knob materials: cap dark/light, rim ring, arc + pointer colour (null = theme accent). */
enum class KnobStyle(val label: String, val desc: String, val dark: Color, val light: Color, val rim: Color?, val arc: Color?) {
    ALUMINUM("Aluminum", "อะลูมิเนียมขัด ขอบสว่าง", Color(0xFF7D8087), Color(0xFFE4E7EC), Color(0xFFEFF1F5), null),
    MATTE("Matte black", "ดำด้านนุ่ม ลายวงละเอียด", Color(0xFF101014), Color(0xFF3A3A40), null, null),
    CHAMPAGNE("Champagne", "ทองแชมเปญอุ่น", Color(0xFF8A6A2A), Color(0xFFF0DCA0), Color(0xFF1A1206), Color(0xFFF2C14E)),
    ROSEGOLD("Rose gold", "โรสโกลด์ ขอบหยัก", Color(0xFF9A5E58), Color(0xFFF5D3CB), Color(0xFF3A1F1C), Color(0xFFF2A394)),
    SAPPHIRE("Sapphire titanium", "ไทเทเนียมน้ำเงินเข้ม แสงฟ้าน้ำแข็ง", Color(0xFF111B2E), Color(0xFF55688A), Color(0xFF1B2C4A), Color(0xFF5CB8FF)),
    EMERALD("Emerald noir", "เขียวมรกตเข้ม แสงเขียว", Color(0xFF0B1F18), Color(0xFF3F7A64), Color(0xFF123227), Color(0xFF3DE89A));
}

/** Soft hue shift helper for derived aurora colours. */
fun Color.hueShift(deg: Float, sat: Float = 1f, v: Float = 1f): Color {
    val hsv = FloatArray(3); android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[0] = (hsv[0] + deg + 360f) % 360f; hsv[1] = (hsv[1] * sat).coerceIn(0f, 1f); hsv[2] = (hsv[2] * v).coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** App-wide appearance options beyond the theme itself. Everything here is persisted and wired to real drawing code. */
object AuraLook {
    private const val P = "hx_look"
    // music reactive
    var coverAccent by mutableStateOf(false)
    var reactive by mutableStateOf(true)
    var pulse by mutableIntStateOf(60)
    var auroraSpeed by mutableIntStateOf(100)
    // wallpaper
    var wpOpacity by mutableIntStateOf(45)
    var wpBlur by mutableIntStateOf(0)
    var wpTint by mutableIntStateOf(30)
    // OLED idle dimming
    var idleOn by mutableStateOf(false)
    var idleSec by mutableIntStateOf(15)
    // premium skin (100 = as designed)
    var gloss by mutableIntStateOf(100)
    var edgeGlow by mutableIntStateOf(100)
    var depth by mutableIntStateOf(100)
    var barOpacity by mutableIntStateOf(100)
    var skin by mutableStateOf("")
    // whole-app zoom (percent of the design size)
    var uiZoom by mutableIntStateOf(60)
    // knobs
    var knobStyle by mutableStateOf(KnobStyle.MATTE)
    var knobGlow by mutableFloatStateOf(1f)

    fun load(c: Context) {
        val p = c.getSharedPreferences(P, Context.MODE_PRIVATE)
        coverAccent = p.getBoolean("ca", false); reactive = p.getBoolean("re", true); pulse = p.getInt("pu", 60).coerceIn(0, 100)
        auroraSpeed = p.getInt("as", 100).coerceIn(0, 250)
        wpOpacity = p.getInt("wo", 45).coerceIn(0, 100); wpBlur = p.getInt("wb", 0).coerceIn(0, 40); wpTint = p.getInt("wt", 30).coerceIn(0, 90)
        idleOn = p.getBoolean("io", false); idleSec = p.getInt("is", 15).coerceIn(5, 120)
        gloss = p.getInt("gl", 100).coerceIn(0, 150); edgeGlow = p.getInt("eg", 100).coerceIn(0, 150)
        depth = p.getInt("dp", 100).coerceIn(0, 150); barOpacity = p.getInt("bo", 100).coerceIn(20, 100)
        skin = p.getString("sk", "") ?: ""
        knobStyle = KnobStyle.entries.firstOrNull { it.name == p.getString("ks", "") } ?: KnobStyle.MATTE
        knobGlow = p.getFloat("kg", 1f).coerceIn(0f, 1.5f)
        uiZoom = p.getInt("uz", 60).coerceIn(40, 120)
    }
    fun save(c: Context) {
        c.getSharedPreferences(P, Context.MODE_PRIVATE).edit()
            .putBoolean("ca", coverAccent).putBoolean("re", reactive).putInt("pu", pulse).putInt("as", auroraSpeed)
            .putInt("wo", wpOpacity).putInt("wb", wpBlur).putInt("wt", wpTint)
            .putBoolean("io", idleOn).putInt("is", idleSec)
            .putInt("gl", gloss).putInt("eg", edgeGlow).putInt("dp", depth).putInt("bo", barOpacity).putString("sk", skin)
            .putInt("uz", uiZoom).putString("ks", knobStyle.name).putFloat("kg", knobGlow).apply()
    }
    fun resetSkin(c: Context) { gloss = 100; edgeGlow = 100; depth = 100; barOpacity = 100; skin = ""; save(c) }
    fun reset(c: Context) {
        coverAccent = false; reactive = true; pulse = 60; auroraSpeed = 100
        wpOpacity = 45; wpBlur = 0; wpTint = 30; idleOn = false; idleSec = 15
        knobStyle = KnobStyle.MATTE; knobGlow = 1f; resetSkin(c)
    }

    /** Theme choices survive a process kill. Stored as plain prefs; values are validated on load. */
    class ThemeSnap(val theme: String, val accent: Int?, val aurora: String, val bright: Float, val dot: Boolean, val panel: Float)
    fun loadTheme(c: Context): ThemeSnap? {
        val p = c.getSharedPreferences(P, Context.MODE_PRIVATE)
        if (!p.contains("th_theme")) return null
        return ThemeSnap(p.getString("th_theme", "") ?: "", if (p.contains("th_acc")) p.getInt("th_acc", 0) else null,
            p.getString("th_aur", "") ?: "", p.getFloat("th_br", 0.85f).coerceIn(0f, 1f), p.getBoolean("th_dot", true), p.getFloat("th_pa", 0.84f).coerceIn(0.2f, 1f))
    }
    fun saveTheme(c: Context, theme: String, accent: Int?, aurora: String, bright: Float, dot: Boolean, panel: Float) {
        c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString("th_theme", theme).putString("th_aur", aurora)
            .putFloat("th_br", bright).putBoolean("th_dot", dot).putFloat("th_pa", panel).apply {
                if (accent != null) putInt("th_acc", accent) else remove("th_acc")
            }.apply()
    }
}


/** True PEQ Response options. Defaults reproduce the original graph; everything extra is opt-in from Settings → Theme. */
object PeqLook {
    private const val P = "hx_peq_look"
    var distill by mutableStateOf(false)
    var showReal by mutableStateOf(false)
    var distillTol by mutableFloatStateOf(2f)
    var realSpeed by mutableFloatStateOf(0.5f)
    /** Graphic skin id: "classic" = the original graph, otherwise one of PeqSkins.all. */
    var skin by mutableStateOf("classic")
    var curveStyle by mutableStateOf("")      // "" = the skin's own style
    var c1 by mutableStateOf("")              // "" = the skin's own creature
    var c2 by mutableStateOf("")
    var atmos by mutableStateOf("")           // "" = skin default; "none" = off; otherwise comma separated ids
    var creatures by mutableStateOf(true)
    var companion by mutableStateOf(true)
    var speed by mutableFloatStateOf(1f)
    var tension by mutableFloatStateOf(0.85f)
    var bloom by mutableFloatStateOf(0.7f)
    var oled by mutableStateOf(false)
    var gpuWater by mutableStateOf(true)
    var scenery by mutableStateOf(true)
    // True PEQ page chips: remembered across pages and restarts
    var phaseOn by mutableStateOf(false)
    var dynOn by mutableStateOf(true)
    var resOn by mutableStateOf(true)
    var grGuardOn by mutableStateOf(true)
    /** Bass & Dynamics page: values locked against accidental changes */
    var dynLocked by mutableStateOf(false)
    /** Japanese washi / sumi-e creature set (rig-based, posture-aware); false = the older vector animals */
    var jpCreatures by mutableStateOf(true)
    /** 0 = washi minimal, 1 = sumi-e ink, 2 = maki-e gold */
    var creatureStyle by mutableStateOf(0)

    fun load(c: Context) {
        val p = c.getSharedPreferences(P, Context.MODE_PRIVATE)
        distill = p.getBoolean("di", false); showReal = p.getBoolean("re", false)
        distillTol = p.getFloat("dt", 2f).coerceIn(0f, 8f); realSpeed = p.getFloat("rs", 0.5f).coerceIn(0f, 1f)
        skin = p.getString("sk", "classic")?.takeIf { it == "classic" || PeqSkins.byId(it) != null } ?: "classic"
        curveStyle = p.getString("cs", "") ?: ""; c1 = p.getString("c1", "") ?: ""; c2 = p.getString("c2", "") ?: ""
        atmos = p.getString("at", "") ?: ""
        creatures = p.getBoolean("cr", true); companion = p.getBoolean("co", true)
        speed = p.getFloat("sp", 1f).coerceIn(0.3f, 2f); tension = p.getFloat("te", 0.85f).coerceIn(0f, 1f); bloom = p.getFloat("bl", 0.7f).coerceIn(0f, 1f)
        oled = p.getBoolean("ol", false); gpuWater = p.getBoolean("gw", true); scenery = p.getBoolean("sc", true)
        phaseOn = p.getBoolean("ph", false); dynOn = p.getBoolean("dy", true); resOn = p.getBoolean("rz", true); grGuardOn = p.getBoolean("gg", true); dynLocked = p.getBoolean("dl", false); jpCreatures = p.getBoolean("jp", true); creatureStyle = p.getInt("cst", 0).coerceIn(0, 2)
    }
    fun save(c: Context) {
        c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putBoolean("di", distill).putBoolean("re", showReal)
            .putFloat("dt", distillTol).putFloat("rs", realSpeed).putString("sk", skin).putString("cs", curveStyle)
            .putString("c1", c1).putString("c2", c2).putString("at", atmos).putBoolean("cr", creatures).putBoolean("co", companion)
            .putFloat("sp", speed).putFloat("te", tension).putFloat("bl", bloom).putBoolean("ol", oled).putBoolean("gw", gpuWater).putBoolean("sc", scenery)
            .putBoolean("ph", phaseOn).putBoolean("dy", dynOn).putBoolean("rz", resOn).putBoolean("gg", grGuardOn).putBoolean("dl", dynLocked).putBoolean("jp", jpCreatures).putInt("cst", creatureStyle).apply()
    }
    fun reset(c: Context) {
        distill = false; showReal = false; distillTol = 2f; realSpeed = 0.5f; skin = "classic"; curveStyle = ""; c1 = ""; c2 = ""; atmos = ""
        creatures = true; companion = true; speed = 1f; tension = 0.85f; bloom = 0.7f; oled = false; gpuWater = true; scenery = true; save(c)
    }
}
