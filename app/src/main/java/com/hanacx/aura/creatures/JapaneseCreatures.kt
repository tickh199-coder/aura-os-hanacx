@file:Suppress("unused", "SpellCheckingInspection")

package com.hanacx.aura.creatures

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp as lerpColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

// ══════════════════════════════════════════════════════════════════════════════
// Japanese Creatures Motion & Surface Engine — V2.0 (Pure Creature Module)
// ──────────────────────────────────────────────────────────────────────────────
// ออกแบบแยกอิสระ 100% (ไม่มีพื้นหลังกระดาษ กริด หรือคลื่น EQ) เพื่อเสียบเข้ากับ
// Canvas และระบบ EQ ที่มีอยู่เดิมในแอป Android (Jetpack Compose) ได้ทันที
//
// ไฮไลต์ที่อัปเกรดใน V2.0:
//  • สัตว์และโคมลอยครบทั้ง 12 แบบ พร้อมกายวิภาคและพื้นผิวซ้อนหลายชั้น
//  • รองรับ 10 พฤติกรรม (CreaturePosture): ยืน นั่ง นอน เดิน/ย่อง ว่าย บิน กระโจน
//    เลียขน/เล่น และร้อง/เปล่งแสงสอดรับท่อนฮุคหรือเสียงร้อง (Vocal / Chorus)
//  • รองรับ 3 สไตล์พื้นผิว (CreatureSurfaceStyle):
//      - WASHI_MINIMAL : เรียบคมมินิมอลญี่ปุ่น ไร้เส้นขอบการ์ตูนหนา
//      - SUMI_E_INK    : เพิ่มเส้นฝีแปรงแห้ง ละอองหมึกดำ-แดงชาด และมิติหมึกซึม
//      - MAKI_E_GOLD   : เพิ่มขอบทองคำเปลวละเอียด (Maki-e) และลายเส้นสีทอง
//  • Analytical 2-Bone IK สำหรับขาจิ้งจอก แมว และมังกร ให้ท่ายืน/นั่ง/เดิน/นอน/กระโจนสมจริง
//  • Multi-node Spine (22–30 ข้อต่อ) สำหรับมังกร วาฬ และปลาคราฟ ลายติดกระดูกไม่เลื่อนหลุด
//  • ระบบ CreatureAnchorTuning จูนจุดสัมผัสพื้น (groundOffsetY) และความเอียงตามเส้น EQ
// ══════════════════════════════════════════════════════════════════════════════

// ──────────────────────────────────────────────────────────────────────────────
// 1. ชุดสีธีมญี่ปุ่น (Washi × Sumi-e × Maki-e Palette)
// ──────────────────────────────────────────────────────────────────────────────
object CreaturePalette {
    val DeepInk       = Color(0xFF171E24)
    val InkCharcoal   = Color(0xFF28323B)
    val SoftInk       = Color(0xFF424E58)
    val DeepNavy      = Color(0xFF1A3142)
    val SlateBlue     = Color(0xFF2D4E63)
    val SlateTeal     = Color(0xFF3B6675)
    val JadeMist      = Color(0xFF56828B)
    val MistGray      = Color(0xFF8B99A3)
    val LightMist     = Color(0xFFC9D4DA)
    val PaleWash      = Color(0xFFE5EAEC)
    val IvoryCream    = Color(0xFFF6F2EA)
    val WarmCream     = Color(0xFFE9DFCD)
    val PaperShadow   = Color(0xFFD6CBB7)
    val Vermilion     = Color(0xFFC84237)
    val CrimsonDark   = Color(0xFF8F2721)
    val SoftVermilion = Color(0xFFDE7566)
    val CoralMist     = Color(0xFFF0ADA1)
    val GoldLeaf      = Color(0xFFD9AA52)
    val GoldDeep      = Color(0xFFA97B2F)
    val GoldGlow      = Color(0xFFF5CC77)
    val AmberIris     = Color(0xFFD49243)
    val LanternCore   = Color(0xFFFFF4D6)
    val PearlCore     = Color(0xFFFFFBF2)
}

// ──────────────────────────────────────────────────────────────────────────────
// 2. สไตล์พื้นผิว พฤติกรรม และข้อมูลจุดยึดบนเส้น EQ (Tuning)
// ──────────────────────────────────────────────────────────────────────────────
enum class CreatureSurfaceStyle {
    /** เวกเตอร์เรียบแบนคมสไตล์ญี่ปุ่นมินิมอล ไร้เส้นขอบหนา */
    WASHI_MINIMAL,
    /** เพิ่มลายฝีแปรงแห้ง ละอองหมึกพริ้ว และเฉดหมึกซึมดำ-แดงชาด */
    SUMI_E_INK,
    /** เพิ่มเส้นตัดขอบทองคำเปลวละเอียด (Maki-e) ขับความพรีเมียม */
    MAKI_E_GOLD
}

enum class CreaturePosture {
    IDLE,          // พักนิ่ง ลอย/เกาะ หายใจอย่างเป็นธรรมชาติ
    STAND_ALERT,   // ยืนสง่า ชูคอ หูตั้ง/หงอนตั้ง เหลือบมองตื่นตัว
    SIT,           // นั่ง/เกาะพัก พับปีกหรือขาอย่างเรียบร้อย
    LIE_SLEEP,     // นอนขด หลับตาพริ้ม หายใจช้า หรี่แสง
    WALK_PROWL,    // เดินย่อง / เคลื่อนที่สลับขา (2-Bone IK) / ลอยร่อนช้า
    SWIM,          // ว่ายน้ำ โบกหาง/พายครีบเลข 8
    FLY,           // บิน กระพือปีก/เหินลม
    LEAP_ACTION,   // กระโจน พุ่งทะยาน คำราม ขยับพลังเต็มที่
    PLAY_GROOM,    // พฤติกรรมน่ารักประจำตัว (เลียอุ้งเท้า, เล่นลูกไฟ, ก้มไซร้ขน, เป่าฟอง)
    CALL_RESONATE  // ร้องเพลง/คำราม/หอน/เปล่งแสงสอดรับท่อนฮุคหรือเสียงร้อง
}

/**
 * ข้อมูลปรับจูนตำแหน่งวาง (Anchor) และพฤติกรรมตามเส้นคลื่น EQ ของแต่ละตัว
 * สูตรแนะนำ: centerY = eqWaveY - ((groundOffsetY + defaultAirLift) * baseScale * scaleMultiplier)
 */
data class CreatureAnchorTuning(
    val groundOffsetY: Float,     // ระยะชดเชยจากจุดกึ่งกลางตัวลงมายังพื้นสัมผัส (logical px)
    val slopeFollow: Float,       // 0f = ตั้งตรงเสมอ (เช่น แมว/โคม), 1f = เอียงขนานคลื่นเต็มที่
    val scaleMultiplier: Float,   // ปรับสเกลให้ขนาดสายตาของทั้ง 12 ตัวสมดุลเท่ากัน
    val visualRadius: Float,      // รัศมีขอบเขตภาพโดยประมาณรอบ (0,0)
    val defaultAirLift: Float = 0f // ระยะลอยเหนือเส้นคลื่น EQ สำหรับสัตว์ปีก/โคม/แมงกะพรุน
)

enum class CreatureType(
    val labelTh: String,
    val labelEn: String,
    val motifJa: String,
    val supportedPostures: List<CreaturePosture>,
    val defaultPosture: CreaturePosture,
    val tuning: CreatureAnchorTuning
) {
    DRAGON(
        labelTh = "มังกรฟ้า",
        labelEn = "Celestial Blue Dragon",
        motifJa = "青龍 (Seiryū)",
        supportedPostures = listOf(
            CreaturePosture.FLY, CreaturePosture.STAND_ALERT, CreaturePosture.LIE_SLEEP,
            CreaturePosture.WALK_PROWL, CreaturePosture.LEAP_ACTION, CreaturePosture.PLAY_GROOM,
            CreaturePosture.CALL_RESONATE, CreaturePosture.IDLE
        ),
        defaultPosture = CreaturePosture.FLY,
        tuning = CreatureAnchorTuning(8f, 0.58f, 1.05f, 88f, 16f)
    ),
    HUMMINGBIRD(
        labelTh = "ฮัมมิงเบิร์ด",
        labelEn = "Ruby-Throat Hummingbird",
        motifJa = "蜂鳥 (Hachidori)",
        supportedPostures = listOf(
            CreaturePosture.FLY, CreaturePosture.IDLE, CreaturePosture.SIT,
            CreaturePosture.LIE_SLEEP, CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE,
            CreaturePosture.LEAP_ACTION
        ),
        defaultPosture = CreaturePosture.FLY,
        tuning = CreatureAnchorTuning(24f, 0.25f, 0.94f, 76f, 30f)
    ),
    KITSUNE(
        labelTh = "จิ้งจอกเก้าหาง",
        labelEn = "Nine-Tail Kitsune",
        motifJa = "九尾狐 (Kyūbi no Kitsune)",
        supportedPostures = listOf(
            CreaturePosture.STAND_ALERT, CreaturePosture.WALK_PROWL, CreaturePosture.SIT,
            CreaturePosture.LIE_SLEEP, CreaturePosture.LEAP_ACTION, CreaturePosture.PLAY_GROOM,
            CreaturePosture.CALL_RESONATE, CreaturePosture.IDLE
        ),
        defaultPosture = CreaturePosture.STAND_ALERT,
        tuning = CreatureAnchorTuning(30f, 0.35f, 1.04f, 88f, 0f)
    ),
    WHALE(
        labelTh = "วาฬแสงดาว",
        labelEn = "Starlight Whale",
        motifJa = "星鯨 (Hoshi Kujira)",
        supportedPostures = listOf(
            CreaturePosture.SWIM, CreaturePosture.IDLE, CreaturePosture.LIE_SLEEP,
            CreaturePosture.LEAP_ACTION, CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE
        ),
        defaultPosture = CreaturePosture.SWIM,
        tuning = CreatureAnchorTuning(6f, 0.65f, 1.08f, 90f, 6f)
    ),
    JELLYFISH(
        labelTh = "แมงกะพรุนคู่",
        labelEn = "Twin Jellyfish",
        motifJa = "双海月 (Kurage)",
        supportedPostures = listOf(
            CreaturePosture.SWIM, CreaturePosture.IDLE, CreaturePosture.LIE_SLEEP,
            CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE
        ),
        defaultPosture = CreaturePosture.SWIM,
        tuning = CreatureAnchorTuning(18f, 0.14f, 0.98f, 80f, 20f)
    ),
    KOI(
        labelTh = "ปลาคราฟ",
        labelEn = "Kohaku Koi",
        motifJa = "紅白鯉 (Kōhaku Koi)",
        supportedPostures = listOf(
            CreaturePosture.SWIM, CreaturePosture.IDLE, CreaturePosture.LIE_SLEEP,
            CreaturePosture.LEAP_ACTION, CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE
        ),
        defaultPosture = CreaturePosture.SWIM,
        tuning = CreatureAnchorTuning(4f, 0.72f, 1.02f, 82f, 0f)
    ),
    PHOENIX(
        labelTh = "ฟินิกซ์",
        labelEn = "Hō-ō Phoenix",
        motifJa = "鳳凰 (Hō-ō)",
        supportedPostures = listOf(
            CreaturePosture.FLY, CreaturePosture.STAND_ALERT, CreaturePosture.SIT,
            CreaturePosture.LIE_SLEEP, CreaturePosture.LEAP_ACTION, CreaturePosture.PLAY_GROOM,
            CreaturePosture.CALL_RESONATE, CreaturePosture.IDLE
        ),
        defaultPosture = CreaturePosture.FLY,
        tuning = CreatureAnchorTuning(14f, 0.30f, 1.04f, 88f, 24f)
    ),
    CAT(
        labelTh = "แมว",
        labelEn = "Minimalist Cat",
        motifJa = "猫 (Neko)",
        supportedPostures = listOf(
            CreaturePosture.SIT, CreaturePosture.STAND_ALERT, CreaturePosture.WALK_PROWL,
            CreaturePosture.LIE_SLEEP, CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE,
            CreaturePosture.LEAP_ACTION, CreaturePosture.IDLE
        ),
        defaultPosture = CreaturePosture.SIT,
        tuning = CreatureAnchorTuning(30f, 0.10f, 1.00f, 78f, 0f)
    ),
    BUTTERFLY(
        labelTh = "ผีเสื้อ",
        labelEn = "Swallowtail Butterfly",
        motifJa = "揚羽蝶 (Ageha-Chō)",
        supportedPostures = listOf(
            CreaturePosture.FLY, CreaturePosture.SIT, CreaturePosture.LIE_SLEEP,
            CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE, CreaturePosture.IDLE
        ),
        defaultPosture = CreaturePosture.FLY,
        tuning = CreatureAnchorTuning(18f, 0.22f, 0.94f, 74f, 26f)
    ),
    OWL(
        labelTh = "นกฮูก",
        labelEn = "Horned Owl",
        motifJa = "梟 (Fukurō)",
        supportedPostures = listOf(
            CreaturePosture.STAND_ALERT, CreaturePosture.SIT, CreaturePosture.FLY,
            CreaturePosture.LIE_SLEEP, CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE,
            CreaturePosture.IDLE
        ),
        defaultPosture = CreaturePosture.STAND_ALERT,
        tuning = CreatureAnchorTuning(34f, 0.12f, 0.98f, 80f, 0f)
    ),
    TURTLE(
        labelTh = "เต่าทะเล",
        labelEn = "Kikko Sea Turtle",
        motifJa = "海亀 (Umigame)",
        supportedPostures = listOf(
            CreaturePosture.SWIM, CreaturePosture.IDLE, CreaturePosture.STAND_ALERT,
            CreaturePosture.WALK_PROWL, CreaturePosture.LIE_SLEEP, CreaturePosture.PLAY_GROOM,
            CreaturePosture.CALL_RESONATE
        ),
        defaultPosture = CreaturePosture.SWIM,
        tuning = CreatureAnchorTuning(16f, 0.45f, 1.00f, 80f, 4f)
    ),
    LANTERNS(
        labelTh = "โคมลอย",
        labelEn = "Floating Washi Lanterns",
        motifJa = "灯籠 (Tōrō)",
        supportedPostures = listOf(
            CreaturePosture.IDLE, CreaturePosture.FLY, CreaturePosture.LIE_SLEEP,
            CreaturePosture.LEAP_ACTION, CreaturePosture.PLAY_GROOM, CreaturePosture.CALL_RESONATE
        ),
        defaultPosture = CreaturePosture.IDLE,
        tuning = CreatureAnchorTuning(8f, 0.06f, 1.02f, 84f, 26f)
    );

    /** จับคู่ท่าทางที่ร้องขอให้ตรงกับธรรมชาติของสัตว์ตัวนั้นเสมอ */
    fun resolvePosture(requested: CreaturePosture): CreaturePosture {
        if (requested in supportedPostures) return requested
        return when (requested) {
            CreaturePosture.WALK_PROWL -> listOf(
                CreaturePosture.SWIM, CreaturePosture.FLY, CreaturePosture.STAND_ALERT, CreaturePosture.IDLE
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.SWIM -> listOf(
                CreaturePosture.FLY, CreaturePosture.IDLE, CreaturePosture.LEAP_ACTION
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.FLY -> listOf(
                CreaturePosture.SWIM, CreaturePosture.LEAP_ACTION, CreaturePosture.IDLE
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.SIT -> listOf(
                CreaturePosture.IDLE, CreaturePosture.LIE_SLEEP, CreaturePosture.STAND_ALERT
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.STAND_ALERT -> listOf(
                CreaturePosture.IDLE, CreaturePosture.SIT, CreaturePosture.FLY, CreaturePosture.SWIM
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.LEAP_ACTION -> listOf(
                CreaturePosture.CALL_RESONATE, CreaturePosture.FLY, CreaturePosture.SWIM, CreaturePosture.STAND_ALERT
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.PLAY_GROOM -> listOf(
                CreaturePosture.SIT, CreaturePosture.IDLE
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            CreaturePosture.CALL_RESONATE -> listOf(
                CreaturePosture.STAND_ALERT, CreaturePosture.LEAP_ACTION, CreaturePosture.IDLE
            ).firstOrNull { it in supportedPostures } ?: defaultPosture
            else -> defaultPosture
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 3. อินพุตเสียงจากระบบ EQ เดิม และสถานะการเคลื่อนไหวของสัตว์ (CreatureRigState)
// ──────────────────────────────────────────────────────────────────────────────
data class CreatureAudioInput(
    val bass: Float = 0f,          // 0..1 ความถี่ต่ำ (แรงสั่นลำตัว/ปีกใหญ่/แสงโคม)
    val mid: Float = 0f,           // 0..1 ความถี่กลาง (จังหวะโยกหัว/หาง/คลื่นหูฟัง)
    val high: Float = 0f,          // 0..1 ความถี่สูง (ประกายดาว/ปีกฮัมมิงเบิร์ด/ไฟจิ้งจอก)
    val beatPulse: Float = 0f,     // 0..1 ชีพจรกลองกระแทก (ขยายรูม่านตา/เด้งหัว/ประกายไฟ)
    val vocal: Float = 0f,         // 0..1 พลังเสียงร้อง (ขยับปาก/คลื่นเสียงวงกลม/เรืองแสง)
    val energy: Float = 0f,        // 0..1 ความดังรวม (คำนวณอัตโนมัติหากเว้น 0f)
    val lookTargetX: Float? = null // -1..1 หากต้องการให้สัตว์หันมองตามปุ่มหรือตำแหน่งนิ้ว
)

class CreatureRigState(
    initialType: CreatureType = CreatureType.CAT,
    initialStyle: CreatureSurfaceStyle = CreatureSurfaceStyle.SUMI_E_INK
) {
    private val weights = FloatArray(CreaturePosture.entries.size).also {
        it[initialType.defaultPosture.ordinal] = 1f
    }

    var currentType: CreatureType = initialType
        private set
    var surfaceStyle: CreatureSurfaceStyle = initialStyle
        private set

    var time: Float = 0f
        private set
    var breathPhase: Float = 0f
        private set
    var movePhase: Float = 0f
        private set
    var gaitPhase: Float = 0f
        private set
    var secondaryPhase: Float = 0f
        private set

    var smoothBass: Float = 0f
        private set
    var smoothMid: Float = 0f
        private set
    var smoothHigh: Float = 0f
        private set
    var smoothBeat: Float = 0f
        private set
    var smoothVocal: Float = 0f
        private set
    var smoothEnergy: Float = 0f
        private set

    var blinkAmount: Float = 0f      // 0 = ลืมตา, 1 = หลับตา
        private set
    var pupilScale: Float = 1f       // 0.72..1.38
        private set
    var earTwitchL: Float = 0f       // 0..1 กระตุกหูซ้ายอิสระ
        private set
    var earTwitchR: Float = 0f       // 0..1 กระตุกหูขวาอิสระ
        private set
    var shiverAmount: Float = 0f     // 0..1 สะบัดขน/สะบัดปีกสั้น ๆ
        private set
    var lookX: Float = 0f            // -1..1 เหลือบมองซ้าย-ขวา
        private set
    var lookY: Float = 0f            // -1..1 เหลือบมองขึ้น-ลง

    private var blinkTimer: Float = 2.4f
    private var blinkProgress: Float = -1f
    private var pendingDoubleBlink: Boolean = false
    private var twitchTimerL: Float = 2.9f
    private var twitchTimerR: Float = 4.6f
    private var shiverTimer: Float = 6.5f
    private var gazeTimer: Float = 1.8f
    private var gazeGoalX: Float = 0f
    private var gazeGoalY: Float = 0f

    fun weight(posture: CreaturePosture): Float = weights[posture.ordinal]

    val idleW: Float   get() = weights[CreaturePosture.IDLE.ordinal]
    val standW: Float  get() = weights[CreaturePosture.STAND_ALERT.ordinal]
    val sitW: Float    get() = weights[CreaturePosture.SIT.ordinal]
    val sleepW: Float  get() = weights[CreaturePosture.LIE_SLEEP.ordinal]
    val walkW: Float   get() = weights[CreaturePosture.WALK_PROWL.ordinal]
    val swimW: Float   get() = weights[CreaturePosture.SWIM.ordinal]
    val flyW: Float    get() = weights[CreaturePosture.FLY.ordinal]
    val leapW: Float   get() = weights[CreaturePosture.LEAP_ACTION.ordinal]
    val playW: Float   get() = weights[CreaturePosture.PLAY_GROOM.ordinal]
    val callW: Float   get() = weights[CreaturePosture.CALL_RESONATE.ordinal]

    val activeMoveW: Float  get() = (walkW + swimW + flyW + leapW).coerceIn(0f, 1f)
    val calmRestW: Float    get() = (sitW + sleepW + idleW * 0.5f).coerceIn(0f, 1f)
    val breath: Float       get() = sin(breathPhase) * 0.5f + 0.5f
    val doubleBreath: Float get() = sin(breathPhase * 2f) * 0.5f + 0.5f

    /** สลับสไตล์พื้นผิวแบบเรียลไทม์ */
    fun setStyle(style: CreatureSurfaceStyle) {
        surfaceStyle = style
    }

    /** คืนค่าเมื่อเปลี่ยนชนิดสัตว์ */
    fun resetFor(type: CreatureType, posture: CreaturePosture = type.defaultPosture) {
        currentType = type
        val resolved = type.resolvePosture(posture)
        weights.fill(0f)
        weights[resolved.ordinal] = 1f
        blinkProgress = -1f
        blinkAmount = 0f
        pendingDoubleBlink = false
        earTwitchL = 0f
        earTwitchR = 0f
        shiverAmount = 0f
        gaitPhase = 0f
    }

    /** อัปเดตฟิสิกส์ พฤติกรรม และน้ำหนักท่าทางทุกเฟรม */
    fun step(
        dtSeconds: Float,
        targetPosture: CreaturePosture,
        audio: CreatureAudioInput = CreatureAudioInput(),
        type: CreatureType = currentType,
        style: CreatureSurfaceStyle = surfaceStyle
    ) {
        if (type != currentType) resetFor(type, targetPosture)
        surfaceStyle = style

        val dt = dtSeconds.coerceIn(0f, 0.05f)
        time += dt

        // 1) เกลี่ยน้ำหนักท่าทางทั้ง 10 แบบอย่างนุ่มนวล (exponential smoothing)
        val resolved = currentType.resolvePosture(targetPosture)
        val blendSpeed = if (resolved == CreaturePosture.LEAP_ACTION || resolved == CreaturePosture.CALL_RESONATE) 7.2f else 4.6f
        val blendAlpha = 1f - exp(-dt * blendSpeed)
        var sum = 0f
        for (i in weights.indices) {
            val goal = if (i == resolved.ordinal) 1f else 0f
            weights[i] += (goal - weights[i]) * blendAlpha
            sum += weights[i]
        }
        if (sum > 0.0001f) {
            for (i in weights.indices) weights[i] /= sum
        }

        // 2) Audio Envelopes (Fast Attack, Smooth Musical Release)
        smoothBass   = followEnvelope(smoothBass, audio.bass.coerceIn(0f, 1f), dt, 18f, 5.2f)
        smoothMid    = followEnvelope(smoothMid, audio.mid.coerceIn(0f, 1f), dt, 15f, 5.8f)
        smoothHigh   = followEnvelope(smoothHigh, audio.high.coerceIn(0f, 1f), dt, 20f, 6.8f)
        smoothBeat   = followEnvelope(smoothBeat, audio.beatPulse.coerceIn(0f, 1f), dt, 28f, 7.6f)
        smoothVocal  = followEnvelope(smoothVocal, audio.vocal.coerceIn(0f, 1f), dt, 16f, 4.8f)
        val computedEnergy = if (audio.energy > 0f) audio.energy else (audio.bass * 0.4f + audio.mid * 0.35f + audio.high * 0.25f)
        smoothEnergy = followEnvelope(smoothEnergy, computedEnergy.coerceIn(0f, 1f), dt, 12f, 4.0f)

        // 3) Clocks: การหายใจ, การเคลื่อนไหวหลัก, จังหวะก้าวขา และความเฉื่อยหาง/หนวด
        val breathHz = lerpF(0.42f, 0.22f, sleepW) + activeMoveW * 0.24f + callW * 0.16f + smoothBass * 0.14f
        breathPhase += dt * (2f * PI.toFloat()) * breathHz

        val moveSpeed = lerpF(1.0f, 0.28f, sleepW) +
            swimW * 1.15f + flyW * 1.35f + leapW * 1.85f + playW * 0.85f + callW * 0.55f +
            smoothMid * 0.52f + smoothEnergy * 0.25f
        movePhase += dt * moveSpeed

        val walkSpeed = (walkW * 4.4f + leapW * 1.5f + smoothMid * 1.4f * walkW).coerceAtLeast(0.15f)
        gaitPhase += dt * walkSpeed

        secondaryPhase += dt * (1.8f + smoothHigh * 0.9f + activeMoveW * 0.8f)

        // 4) Natural Blink + Occasional Double Blink
        if (sleepW > 0.65f) {
            blinkAmount = lerpF(blinkAmount, 1f, 1f - exp(-dt * 6.5f))
            blinkProgress = -1f
            pendingDoubleBlink = false
        } else {
            blinkTimer -= dt
            if (blinkTimer <= 0f && blinkProgress < 0f) {
                blinkProgress = 0f
                val h = hash01(time * 7.1f + 3.3f)
                pendingDoubleBlink = h > 0.78f && standW < 0.7f
                blinkTimer = 2.4f + h * 2.8f
            }
            if (blinkProgress >= 0f) {
                blinkProgress += dt / 0.17f
                blinkAmount = when {
                    blinkProgress < 0.45f -> blinkProgress / 0.45f
                    blinkProgress <= 1f -> (1f - blinkProgress) / 0.55f
                    else -> {
                        blinkProgress = if (pendingDoubleBlink) {
                            pendingDoubleBlink = false
                            0f
                        } else -1f
                        0f
                    }
                }
            } else {
                blinkAmount = lerpF(blinkAmount, 0f, 1f - exp(-dt * 14f))
            }
        }

        // 5) Pupil Dilation (เบิกกว้างเมื่อตื่นตัว/เล่น/จังหวะบีท)
        val goalPupil = (0.95f + smoothBeat * 0.26f + standW * 0.14f + playW * 0.18f - sleepW * 0.22f)
            .coerceIn(0.72f, 1.38f)
        pupilScale = lerpF(pupilScale, goalPupil, 1f - exp(-dt * 10f))

        // 6) Independent Ear Twitch & Micro Feather/Fur Shiver
        twitchTimerL -= dt
        if (twitchTimerL <= 0f && sleepW < 0.5f) {
            earTwitchL = 1f
            twitchTimerL = 2.1f + hash01(time * 3.7f + 1.1f) * 3.4f
        } else {
            earTwitchL = (earTwitchL - dt * 5.8f).coerceAtLeast(0f)
        }
        twitchTimerR -= dt
        if (twitchTimerR <= 0f && sleepW < 0.5f) {
            earTwitchR = 1f
            twitchTimerR = 2.8f + hash01(time * 4.3f + 5.7f) * 3.8f
        } else {
            earTwitchR = (earTwitchR - dt * 5.8f).coerceAtLeast(0f)
        }
        shiverTimer -= dt
        if (shiverTimer <= 0f && sleepW < 0.35f) {
            shiverAmount = 1f
            shiverTimer = 5.5f + hash01(time * 2.1f + 9.2f) * 5.0f
        } else {
            shiverAmount = (shiverAmount - dt * 3.6f).coerceAtLeast(0f)
        }

        // 7) Natural Gaze Saccades
        gazeTimer -= dt
        if (audio.lookTargetX != null) {
            gazeGoalX = audio.lookTargetX.coerceIn(-1f, 1f)
            gazeGoalY = sin(time * 0.7f) * 0.25f
        } else if (gazeTimer <= 0f) {
            val alertAmp = (1f - sleepW) * (0.4f + standW * 0.55f + playW * 0.35f)
            gazeGoalX = (hash01(time * 5.3f + 2.1f) * 2f - 1f) * alertAmp
            gazeGoalY = (hash01(time * 6.7f + 4.9f) * 2f - 1f) * alertAmp * 0.6f
            gazeTimer = 1.4f + hash01(time * 2.9f) * 2.2f
        }
        lookX = lerpF(lookX, gazeGoalX, 1f - exp(-dt * 8.5f))
        lookY = lerpF(lookY, gazeGoalY, 1f - exp(-dt * 8.5f))
    }

    private fun followEnvelope(cur: Float, target: Float, dt: Float, attack: Float, release: Float): Float {
        val k = if (target > cur) attack else release
        return cur + (target - cur) * (1f - exp(-dt * k))
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 4. เครื่องมือคณิตศาสตร์ IK, Spine และพื้นผิวศิลปะญี่ปุ่นใช้ร่วมกัน
// ──────────────────────────────────────────────────────────────────────────────
internal fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(lerpF(a.x, b.x, t), lerpF(a.y, b.y, t))

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun hash01(seed: Float): Float {
    val s = sin(seed * 12.9898f + 78.233f) * 43758.5453f
    return s - floor(s)
}

/** ผลลัพธ์ข้อต่อ 2 ท่อนจากสมการ Analytical Inverse Kinematics */
internal data class TwoBoneJoint(val mid: Offset, val end: Offset)

internal fun solveTwoBoneIK(
    root: Offset,
    target: Offset,
    len1: Float,
    len2: Float,
    bendDir: Float // +1f หรือ -1f เพื่อกำหนดฝั่งที่ข้อศอก/เข่าพับ
): TwoBoneJoint {
    val dx = target.x - root.x
    val dy = target.y - root.y
    val rawDist = hypot(dx, dy)
    val maxReach = (len1 + len2) * 0.992f
    val minReach = abs(len1 - len2) + 0.05f
    val dist = rawDist.coerceIn(minReach, maxReach)
    val baseAngle = atan2(dy, dx)
    val cosA = ((len1 * len1 + dist * dist - len2 * len2) / (2f * len1 * dist)).coerceIn(-1f, 1f)
    val angle = baseAngle + bendDir * acos(cosA)
    val mid = Offset(root.x + cos(angle) * len1, root.y + sin(angle) * len1)
    val end = if (rawDist > maxReach && rawDist > 0.001f) {
        Offset(root.x + dx / rawDist * maxReach, root.y + dy / rawDist * maxReach)
    } else target
    return TwoBoneJoint(mid, end)
}

internal data class SpineNode(
    val x: Float, val y: Float,
    val tx: Float, val ty: Float,
    val nx: Float, val ny: Float,
    val radius: Float, val u: Float
)

internal fun buildSpineNodes(raw: List<Offset>, radiusAt: (Float) -> Float): List<SpineNode> {
    val n = raw.size
    if (n < 2) return emptyList()
    return List(n) { i ->
        val u = i.toFloat() / (n - 1).toFloat()
        val prev = raw[(i - 1).coerceAtLeast(0)]
        val next = raw[(i + 1).coerceAtMost(n - 1)]
        val dx = next.x - prev.x
        val dy = next.y - prev.y
        val len = hypot(dx, dy).coerceAtLeast(0.0001f)
        val tx = dx / len
        val ty = dy / len
        SpineNode(raw[i].x, raw[i].y, tx, ty, -ty, tx, radiusAt(u), u)
    }
}

internal fun buildRibbonPath(nodes: List<SpineNode>): Path = Path().apply {
    if (nodes.size < 2) return@apply
    moveTo(nodes[0].x + nodes[0].nx * nodes[0].radius, nodes[0].y + nodes[0].ny * nodes[0].radius)
    for (i in 1 until nodes.size) {
        val p = nodes[i]
        lineTo(p.x + p.nx * p.radius, p.y + p.ny * p.radius)
    }
    for (i in nodes.lastIndex downTo 0) {
        val p = nodes[i]
        lineTo(p.x - p.nx * p.radius, p.y - p.ny * p.radius)
    }
    close()
}

internal fun DrawScope.drawSoftGlow(center: Offset, radius: Float, color: Color, alpha: Float) {
    val r = radius.coerceAtLeast(0.5f)
    val a = alpha.coerceIn(0f, 1f)
    if (a <= 0.01f) return
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = a), Color.Transparent), center = center, radius = r),
        radius = r,
        center = center
    )
}

internal fun DrawScope.drawMicroDroplet(
    center: Offset, radius: Float,
    tint: Color = CreaturePalette.LightMist, alpha: Float = 0.72f
) {
    val r = radius.coerceAtLeast(0.6f)
    drawCircle(tint.copy(alpha = alpha * 0.42f), r, center)
    drawCircle(CreaturePalette.IvoryCream.copy(alpha = alpha * 0.85f), r, center, style = Stroke(0.75f))
    drawCircle(CreaturePalette.PearlCore.copy(alpha = alpha), r * 0.28f, Offset(center.x - r * 0.3f, center.y - r * 0.3f))
}

internal fun DrawScope.drawGoldAccent(rig: CreatureRigState, path: Path, width: Float = 1.0f, alpha: Float = 0.78f) {
    if (rig.surfaceStyle != CreatureSurfaceStyle.MAKI_E_GOLD) return
    drawPath(
        path,
        brush = Brush.linearGradient(
            listOf(CreaturePalette.GoldDeep, CreaturePalette.GoldGlow, CreaturePalette.GoldLeaf)
        ),
        alpha = alpha,
        style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

/** ฝีแปรงแห้งสไตล์ Sumi-e (แสดงชัดขึ้นในโหมด SUMI_E_INK) */
internal fun DrawScope.drawDryBrushLines(
    rig: CreatureRigState,
    start: Offset,
    end: Offset,
    normal: Offset,
    color: Color,
    count: Int = 3,
    spread: Float = 4.2f,
    baseWidth: Float = 0.9f
) {
    if (rig.surfaceStyle != CreatureSurfaceStyle.SUMI_E_INK) return
    for (i in 0 until count) {
        val frac = if (count == 1) 0f else (i.toFloat() / (count - 1f) - 0.5f) * 2f
        val off = normal * (frac * spread)
        val shorten = abs(frac) * 0.14f
        val p0 = lerpOffset(start, end, shorten) + off
        val p1 = lerpOffset(start, end, 1f - shorten * 0.7f) + off
        drawLine(
            color = color.copy(alpha = (0.38f - abs(frac) * 0.14f).coerceAtLeast(0.12f)),
            start = p0,
            end = p1,
            strokeWidth = (baseWidth * (1f - abs(frac) * 0.3f)).coerceAtLeast(0.45f),
            cap = StrokeCap.Round
        )
    }
}

/** ละอองหมึกออร์แกนิก (Sumi-e splatter) ลอยคงที่รอบตัวสัตว์ในโหมด SUMI_E_INK */
internal fun DrawScope.drawOrganicInkFlecks(
    rig: CreatureRigState,
    radius: Float,
    count: Int = 7,
    seed: Float = 1.7f
) {
    if (rig.surfaceStyle != CreatureSurfaceStyle.SUMI_E_INK) return
    val driftAlpha = lerpF(0.65f, 0.25f, rig.sleepW)
    for (i in 0 until count) {
        val h1 = hash01(seed + i * 3.17f)
        val h2 = hash01(seed + i * 7.53f)
        val ang = h1 * 2f * PI.toFloat() + sin(rig.secondaryPhase * 0.25f + i) * 0.08f
        val dist = radius * (0.68f + h2 * 0.38f)
        val fx = cos(ang) * dist
        val fy = sin(ang) * dist + sin(rig.movePhase * 0.8f + i * 1.4f) * 3.5f
        val r = 1.0f + (h1 * h2) * 2.8f
        val isRed = i % 3 == 0
        drawCircle(
            color = (if (isRed) CreaturePalette.Vermilion else CreaturePalette.InkCharcoal)
                .copy(alpha = (0.32f + h2 * 0.38f) * driftAlpha),
            radius = r,
            center = Offset(fx, fy)
        )
    }
}

/** คลื่นเสียงสะท้อนรอบตัวสัตว์เมื่อร้อง/คำราม (CALL_RESONATE) */
internal fun DrawScope.drawResonanceRings(
    origin: Offset,
    callW: Float,
    vocal: Float,
    phase: Float,
    color: Color = CreaturePalette.Vermilion,
    maxRadius: Float = 44f
) {
    val strength = (callW * 0.85f + vocal * 0.55f).coerceIn(0f, 1f)
    if (strength <= 0.08f) return
    for (i in 0..2) {
        val u = (phase * 0.72f + i * 0.33f) % 1f
        val r = 8f + u * maxRadius * (0.75f + strength * 0.45f)
        drawCircle(
            color = color.copy(alpha = (1f - u) * 0.48f * strength),
            radius = r,
            center = origin,
            style = Stroke(width = lerpF(2.2f, 0.7f, u))
        )
    }
}

/** ตัวโน้ตเล็กสไตล์พู่กันลอยขึ้นเมื่อแมว/นกร้องตามเสียงเพลง */
internal fun DrawScope.drawFloatingNoteGlyph(
    origin: Offset,
    color: Color,
    alpha: Float,
    scale: Float = 1f
) {
    if (alpha <= 0.05f) return
    withTransform({
        translate(origin.x, origin.y)
        scale(scale, scale, Offset.Zero)
    }) {
        drawOval(color.copy(alpha = alpha), Offset(-3.2f, -1.8f), Size(5.6f, 4.0f))
        drawLine(color.copy(alpha = alpha), Offset(2.0f, 0f), Offset(2.0f, -10.5f), 1.4f, StrokeCap.Round)
        drawPath(
            Path().apply {
                moveTo(2.0f, -10.5f)
                cubicTo(6.5f, -9.5f, 7.2f, -5.5f, 4.6f, -4.5f)
            },
            color.copy(alpha = alpha),
            style = Stroke(1.3f, cap = StrokeCap.Round)
        )
    }
}

/** ดวงตาที่มีชีวิต: กะพริบ, หลับตาพริ้ม, ม่านตาขยายตามจังหวะ, สะท้อนแสงคู่ */
internal fun DrawScope.drawExpressiveEye(
    center: Offset,
    rx: Float,
    ry: Float,
    blink: Float,
    sleepW: Float,
    lookX: Float = 0f,
    lookY: Float = 0f,
    pupilScale: Float = 1f,
    scleraColor: Color = CreaturePalette.IvoryCream,
    irisColor: Color = CreaturePalette.Vermilion,
    pupilColor: Color = CreaturePalette.DeepInk,
    tiltDeg: Float = 0f,
    happySmile: Float = 0f
) {
    val closure = maxOf(blink, sleepW, happySmile * 0.85f).coerceIn(0f, 1f)
    withTransform({
        translate(center.x, center.y)
        rotate(tiltDeg, Offset.Zero)
    }) {
        if (closure >= 0.80f) {
            val curveDir = if (happySmile > sleepW) -1f else 1f
            val arc = Path().apply {
                moveTo(-rx * 1.05f, 0f)
                cubicTo(
                    -rx * 0.35f, ry * 0.85f * curveDir,
                    rx * 0.35f, ry * 0.85f * curveDir,
                    rx * 1.05f, 0f
                )
            }
            drawPath(arc, pupilColor, style = Stroke((ry * 0.56f).coerceAtLeast(1.15f), cap = StrokeCap.Round))
        } else {
            val openScale = (1f - closure).coerceAtLeast(0.14f)
            val curRy = ry * openScale
            drawOval(scleraColor, Offset(-rx, -curRy), Size(rx * 2f, curRy * 2f))
            val px = lookX * rx * 0.28f
            val py = lookY * curRy * 0.20f
            val minR = minOf(rx, curRy)
            val irisR = minR * 0.80f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(lerpColor(irisColor, CreaturePalette.GoldGlow, 0.35f), irisColor),
                    center = Offset(px, py),
                    radius = irisR
                ),
                radius = irisR,
                center = Offset(px, py)
            )
            val pupR = (minR * 0.44f * pupilScale).coerceAtMost(irisR * 0.86f)
            drawCircle(pupilColor, pupR, Offset(px, py))
            drawCircle(CreaturePalette.PearlCore, minR * 0.23f, Offset(px - rx * 0.20f, py - curRy * 0.22f))
            drawCircle(CreaturePalette.PearlCore.copy(alpha = 0.72f), minR * 0.10f, Offset(px + rx * 0.18f, py + curRy * 0.20f))
            val lid = Path().apply {
                moveTo(-rx * 1.12f, 0.2f)
                cubicTo(-rx * 0.42f, -curRy * 1.38f, rx * 0.42f, -curRy * 1.38f, rx * 1.12f, 0.2f)
            }
            drawPath(lid, pupilColor, style = Stroke(1.35f, cap = StrokeCap.Round))
        }
    }
}

/** ใบขนปีกที่มีก้านกลาง ร่องขนละเอียด และรองรับขอบทอง Maki-e */
internal fun DrawScope.drawFeatherBlade(
    origin: Offset,
    angleDeg: Float,
    length: Float,
    width: Float,
    baseColor: Color,
    tipColor: Color,
    quillColor: Color = CreaturePalette.IvoryCream.copy(alpha = 0.55f),
    curve: Float = 0f,
    rig: CreatureRigState? = null,
    barbCount: Int = 2
) {
    withTransform({
        translate(origin.x, origin.y)
        rotate(angleDeg, Offset.Zero)
    }) {
        val blade = Path().apply {
            moveTo(0f, 0f)
            cubicTo(length * 0.30f, -width * 0.64f + curve * 0.28f, length * 0.78f, -width * 0.48f + curve, length, curve * 0.82f)
            cubicTo(length * 0.75f, width * 0.56f + curve, length * 0.28f, width * 0.50f + curve * 0.22f, 0f, 0f)
            close()
        }
        drawPath(
            blade,
            brush = Brush.linearGradient(
                colors = listOf(baseColor, baseColor, tipColor),
                start = Offset.Zero,
                end = Offset(length, curve)
            )
        )
        drawPath(
            Path().apply {
                moveTo(0f, 0f)
                cubicTo(length * 0.38f, curve * 0.22f, length * 0.72f, curve * 0.64f, length * 0.94f, curve * 0.78f)
            },
            quillColor,
            style = Stroke(0.75f, cap = StrokeCap.Round)
        )
        if (barbCount > 0 && length > 18f) {
            for (b in 1..barbCount) {
                val u = 0.34f + b * 0.20f
                if (u >= 0.92f) break
                val yMid = curve * u * 0.75f
                drawLine(quillColor.copy(alpha = 0.28f), Offset(length * u, yMid), Offset(length * (u + 0.12f), yMid - width * 0.36f), 0.55f)
                drawLine(quillColor.copy(alpha = 0.24f), Offset(length * u, yMid), Offset(length * (u + 0.12f), yMid + width * 0.34f), 0.55f)
            }
        }
        if (rig != null && rig.surfaceStyle == CreatureSurfaceStyle.MAKI_E_GOLD) {
            drawPath(blade, CreaturePalette.GoldLeaf.copy(alpha = 0.45f), style = Stroke(0.65f))
        }
    }
}

internal fun DrawScope.drawFurTuft(
    origin: Offset, angleDeg: Float, length: Float, width: Float, color: Color
) {
    withTransform({
        translate(origin.x, origin.y)
        rotate(angleDeg, Offset.Zero)
    }) {
        val tuft = Path().apply {
            moveTo(0f, -width * 0.5f)
            cubicTo(length * 0.45f, -width * 0.38f, length * 0.78f, -width * 0.12f, length, 0f)
            cubicTo(length * 0.75f, width * 0.18f, length * 0.40f, width * 0.45f, 0f, width * 0.5f)
            close()
        }
        drawPath(tuft, color)
    }
}

internal fun DrawScope.drawScaleArc(
    center: Offset, radius: Float, angleDeg: Float, color: Color, strokeWidth: Float = 0.85f
) {
    withTransform({
        translate(center.x, center.y)
        rotate(angleDeg, Offset.Zero)
    }) {
        drawArc(
            color = color,
            startAngle = -65f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(-radius, -radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(strokeWidth, cap = StrokeCap.Round)
        )
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 5. ตัวเรียกหลักสำหรับเสียบเข้ากับ Canvas ในแอปของคุณ
// ──────────────────────────────────────────────────────────────────────────────
fun DrawScope.drawJapaneseCreature(
    rig: CreatureRigState,
    center: Offset,
    scale: Float = minOf(size.width, size.height) / 185f,
    rotationDeg: Float = 0f,
    showDebugAnchor: Boolean = false
) {
    val finalScale = scale * rig.currentType.tuning.scaleMultiplier
    withTransform({
        translate(left = center.x, top = center.y)
        rotate(degrees = rotationDeg, pivot = Offset.Zero)
        scale(scaleX = finalScale, scaleY = finalScale, pivot = Offset.Zero)
    }) {
        when (rig.currentType) {
            CreatureType.DRAGON      -> drawDragonV2(rig)
            CreatureType.HUMMINGBIRD -> drawHummingbirdV2(rig)
            CreatureType.KITSUNE     -> drawKitsuneV2(rig)
            CreatureType.WHALE       -> drawWhaleV2(rig)
            CreatureType.JELLYFISH   -> drawJellyfishPairV2(rig)
            CreatureType.KOI         -> drawKoiV2(rig)
            CreatureType.PHOENIX     -> drawPhoenixV2(rig)
            CreatureType.CAT         -> drawCatV2(rig)
            CreatureType.BUTTERFLY   -> drawButterflyV2(rig)
            CreatureType.OWL         -> drawOwlV2(rig)
            CreatureType.TURTLE      -> drawSeaTurtleV2(rig)
            CreatureType.LANTERNS    -> drawSkyLanternsV2(rig)
        }
        if (showDebugAnchor) {
            val gY = rig.currentType.tuning.groundOffsetY
            drawCircle(CreaturePalette.Vermilion.copy(alpha = 0.25f), rig.currentType.tuning.visualRadius, Offset.Zero, style = Stroke(0.9f))
            drawLine(Color(0xFF00AA88), Offset(-14f, gY), Offset(14f, gY), 1.2f)
            drawCircle(Color(0xFF00AA88), 3f, Offset(0f, gY))
            drawLine(CreaturePalette.Vermilion, Offset(-6f, 0f), Offset(6f, 0f), 1.0f)
            drawLine(CreaturePalette.Vermilion, Offset(0f, -6f), Offset(0f, 6f), 1.0f)
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 6. การวาดสัตว์และโคมลอยทั้ง 12 แบบ (V2 — รายละเอียดสูง + IK + พื้นผิว 3 สไตล์)
// ──────────────────────────────────────────────────────────────────────────────

// [01] มังกรฟ้า — แกนหลัง 30 ข้อ, 4 ขา IK มีกรงเล็บ, เกล็ดซ้อน 2 แถว, ครีบไฟ, คำราม/ขดกอดไข่มุก
private fun DrawScope.drawDragonV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val g = rig.gaitPhase
    val b = rig.breath
    val bass = rig.smoothBass
    val high = rig.smoothHigh
    val flyW = rig.flyW + rig.idleW * 0.65f
    val standW = rig.standW
    val sleepW = rig.sleepW
    val walkW = rig.walkW
    val leapW = rig.leapW
    val playW = rig.playW
    val callW = rig.callW

    drawOrganicInkFlecks(rig, 72f, count = 9, seed = 1.1f)

    val count = 30
    val rawPoints = List(count) { i ->
        val u = i.toFloat() / (count - 1).toFloat()
        val amp = 0.30f + 0.70f * (1f - u) * (1f - u * 0.35f)                 // head steady, tail whips
        val wave = (sin(u * 2.2f * PI.toFloat() - t * 1.9f) * (16f + bass * 5f) +
                    sin(u * 4.6f * PI.toFloat() - t * 2.9f + 1.3f) * (2.6f + bass * 2.2f) * (1f - u)) * amp
        val pFly = Offset(lerpF(-72f, 48f, u), wave * (1f - u * 0.16f) - 4f)
        val pStand = Offset(
            lerpF(-56f, 24f, u) + sin(u * 2.4f * PI.toFloat()) * 16f,
            lerpF(26f, -44f, u) + cos(u * 1.8f * PI.toFloat()) * 8f + sin(t * 2f - u * 4f) * 2.2f
        )
        val pWalk = Offset(
            lerpF(-68f, 48f, u),
            12f + sin(u * 3.0f * PI.toFloat() - g * 1.5f) * 9.5f * (1f - abs(u - 0.5f) * 0.4f)
        )
        val pLeap = Offset(
            lerpF(-64f, 46f, u) + sin(u * PI.toFloat()) * 10f,
            lerpF(32f, -38f, u) - sin(u * PI.toFloat()) * 22f + sin(t * 3.2f - u * 5f) * 5f
        )
        val sAng = lerpF(2.58f * PI.toFloat(), 0.70f * PI.toFloat(), u)
        val rSleep = 33f + b * 2.8f - (1f - u) * 7f
        val pSleep = Offset(cos(sAng) * rSleep * 1.24f, 6f + sin(sAng) * rSleep * 0.80f)
        val pPlay = Offset(
            cos(u * 2.1f * PI.toFloat() + t * 0.9f) * lerpF(52f, 22f, u),
            sin(u * 2.1f * PI.toFloat() + t * 0.9f) * lerpF(30f, 18f, u)
        )
        val totalRest = (flyW + callW * 0.5f).coerceAtLeast(0.001f)
        val sumW = totalRest + standW + sleepW + walkW + leapW + playW
        Offset(
            (pFly.x * totalRest + pStand.x * standW + pSleep.x * sleepW + pWalk.x * walkW + pLeap.x * leapW + pPlay.x * playW) / sumW,
            (pFly.y * totalRest + pStand.y * standW + pSleep.y * sleepW + pWalk.y * walkW + pLeap.y * leapW + pPlay.y * playW) / sumW
        )
    }

    val nodes = buildSpineNodes(rawPoints) { u ->
        when {
            u < 0.22f -> lerpF(2.2f, 7.6f, u / 0.22f)
            u < 0.78f -> lerpF(7.6f, 10.6f, sin(((u - 0.22f) / 0.56f) * PI.toFloat()))
            else      -> lerpF(9.4f, 6.2f, (u - 0.78f) / 0.22f)
        } * (1f + b * 0.048f)
    }

    val head = nodes.last()
    val pearlPos = when {
        sleepW > 0.55f -> Offset(0f, 8f)
        playW > 0.45f  -> Offset(cos(t * 2.2f) * 14f, sin(t * 2.2f) * 10f)
        else           -> Offset(head.x + head.tx * 26f + sin(t * 1.5f) * 3f, head.y + head.ty * 26f + cos(t * 1.8f) * 3f)
    }
    val pearlGlowAlpha = lerpF(0.45f + callW * 0.35f + bass * 0.2f, 0.16f, sleepW)
    drawSoftGlow(pearlPos, 18f + bass * 8f + callW * 8f, CreaturePalette.Vermilion, pearlGlowAlpha)
    drawCircle(CreaturePalette.PearlCore, 5.4f + bass * 1.5f, pearlPos)
    drawCircle(CreaturePalette.GoldGlow.copy(alpha = 0.65f), 2.2f, Offset(pearlPos.x - 1.5f, pearlPos.y - 1.5f))

    // ขา 2 คู่แบบ 2-Bone IK พร้อมกรงเล็บแดง 3 นิ้ว
    listOf(Pair(nodes[8], 0f), Pair(nodes[20], PI.toFloat())).forEach { (node, phaseOff) ->
        val root = Offset(node.x + node.nx * (node.radius * 0.45f), node.y + node.ny * (node.radius * 0.45f))
        val stepX = sin(g + phaseOff) * 11f * walkW
        val stepY = max(0f, -cos(g + phaseOff)) * 6f * walkW
        val target = if (sleepW > 0.55f) {
            Offset(root.x + node.tx * 8f, root.y + 8f)
        } else {
            Offset(root.x + node.tx * 6f + stepX, root.y + 22f - stepY - leapW * 6f)
        }
        val joint = solveTwoBoneIK(root, target, 12.5f, 12.5f, bendDir = -1f)
        drawLine(CreaturePalette.DeepNavy, root, joint.mid, 5.2f, StrokeCap.Round)
        drawLine(CreaturePalette.SlateBlue, joint.mid, joint.end, 3.9f, StrokeCap.Round)
        drawFurTuft(joint.mid, 162f, 11f, 3.8f, CreaturePalette.LightMist.copy(alpha = 0.85f))
        for (c in -1..1) {
            val ang = (65f + c * 36f) * PI.toFloat() / 180f
            drawLine(CreaturePalette.Vermilion, joint.end, Offset(joint.end.x + cos(ang) * 7f, joint.end.y + sin(ang) * 7f), 1.7f, StrokeCap.Round)
        }
    }

    // พู่ปลายหาง 3 ชั้น
    val tail = nodes.first()
    val tailAng = atan2(-tail.ty, -tail.tx) * 180f / PI.toFloat()
    drawFeatherBlade(Offset(tail.x, tail.y), tailAng - 20f, 18f, 6.2f, CreaturePalette.MistGray, CreaturePalette.Vermilion, curve = 3.5f, rig = rig)
    drawFeatherBlade(Offset(tail.x, tail.y), tailAng, 22f, 5.8f, CreaturePalette.InkCharcoal, CreaturePalette.SoftVermilion, curve = 0f, rig = rig)
    drawFeatherBlade(Offset(tail.x, tail.y), tailAng + 18f, 15f, 5.2f, CreaturePalette.LightMist, CreaturePalette.SlateBlue, curve = -2.5f, rig = rig)

    // ครีบหลังและแผงไฟแดงชาดตามกระดูกสันหลัง
    for (i in 2 until count - 2) {
        val p = nodes[i]
        val flare = 1f + standW * 0.45f + callW * 0.50f + bass * 0.35f - sleepW * 0.45f
        val sLen = (6.5f + (if (i % 2 == 0) 4.4f else 1.5f)) * flare * sin(p.u * PI.toFloat()).coerceAtLeast(0.42f)
        val b1 = Offset(p.x - p.nx * (p.radius - 1f) - p.tx * 2.4f, p.y - p.ny * (p.radius - 1f) - p.ty * 2.4f)
        val b2 = Offset(p.x - p.nx * (p.radius - 1f) + p.tx * 2.6f, p.y - p.ny * (p.radius - 1f) + p.ty * 2.6f)
        val tip = Offset(b1.x - p.nx * sLen - p.tx * 4.2f, b1.y - p.ny * sLen - p.ty * 4.2f)
        val fin = Path().apply { moveTo(b1.x, b1.y); lineTo(tip.x, tip.y); lineTo(b2.x, b2.y); close() }
        drawPath(fin, if (i % 3 == 0) CreaturePalette.CrimsonDark else CreaturePalette.Vermilion)
        if (rig.surfaceStyle == CreatureSurfaceStyle.MAKI_E_GOLD && i % 2 == 0) {
            drawLine(CreaturePalette.GoldGlow.copy(alpha = 0.7f), b1, tip, 0.8f, StrokeCap.Round)
        }
    }

    // ลำตัว เกล็ดซ้อน 2 ชั้น + แถบท้องครีมแบ่งปล้อง
    val bodyPath = buildRibbonPath(nodes)
    clipPath(bodyPath) {
        drawPath(
            bodyPath,
            brush = Brush.linearGradient(
                listOf(CreaturePalette.DeepNavy, CreaturePalette.SlateBlue, CreaturePalette.SlateTeal),
                start = Offset(nodes.first().x, nodes.first().y - 34f),
                end = Offset(head.x, head.y + 34f)
            )
        )
        val belly = Path().apply {
            moveTo(nodes[0].x + nodes[0].nx * nodes[0].radius * 0.22f, nodes[0].y + nodes[0].ny * nodes[0].radius * 0.22f)
            for (i in 1 until nodes.size) {
                val p = nodes[i]
                lineTo(p.x + p.nx * p.radius * 0.14f, p.y + p.ny * p.radius * 0.14f)
            }
            for (i in nodes.lastIndex downTo 0) {
                val p = nodes[i]
                lineTo(p.x + p.nx * (p.radius + 2.5f), p.y + p.ny * (p.radius + 2.5f))
            }
            close()
        }
        drawPath(belly, CreaturePalette.IvoryCream.copy(alpha = 0.94f))
        for (i in 2 until nodes.lastIndex) {
            val p = nodes[i]
            val deg = atan2(p.ty, p.tx) * 180f / PI.toFloat()
            val shimmer = (0.30f + (sin(t * 2.8f - p.u * 12f) * 0.5f + 0.5f) * (0.25f + high * 0.5f))
            val scCol = if (rig.surfaceStyle == CreatureSurfaceStyle.MAKI_E_GOLD) CreaturePalette.GoldLeaf else CreaturePalette.LightMist
            drawScaleArc(Offset(p.x - p.nx * p.radius * 0.45f, p.y - p.ny * p.radius * 0.45f), p.radius * 0.48f, deg, scCol.copy(alpha = shimmer), 0.9f)
            if (i % 2 == 0) {
                drawScaleArc(Offset(p.x - p.nx * p.radius * 0.14f, p.y - p.ny * p.radius * 0.14f), p.radius * 0.42f, deg, CreaturePalette.PaleWash.copy(alpha = shimmer * 0.72f), 0.7f)
            }
            drawLine(CreaturePalette.MistGray.copy(alpha = 0.65f), Offset(p.x + p.nx * p.radius * 0.16f, p.y + p.ny * p.radius * 0.16f), Offset(p.x + p.nx * p.radius, p.y + p.ny * p.radius), 0.9f)
        }
        drawDryBrushLines(rig, Offset(nodes[4].x, nodes[4].y), Offset(nodes[24].x, nodes[24].y), Offset(nodes[14].nx, nodes[14].ny), CreaturePalette.DeepInk, 3, 5f, 1.1f)
        // tube shading: light ridge along the back, shadow along the underside -> reads as a round body
        val ridge = Path(); val shade = Path()
        for (i in nodes.indices) {
            val p = nodes[i]
            val rx = p.x - p.nx * p.radius * 0.52f; val ry = p.y - p.ny * p.radius * 0.52f
            val sx = p.x + p.nx * p.radius * 0.62f; val sy = p.y + p.ny * p.radius * 0.62f
            if (i == 0) { ridge.moveTo(rx, ry); shade.moveTo(sx, sy) } else { ridge.lineTo(rx, ry); shade.lineTo(sx, sy) }
        }
        drawPath(shade, Color.Black.copy(alpha = 0.22f), style = Stroke(5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(ridge, Color.White.copy(alpha = 0.20f), style = Stroke(3.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawPath(bodyPath, CreaturePalette.DeepInk.copy(alpha = 0.35f), style = Stroke(1.0f))
    drawGoldAccent(rig, bodyPath, 0.85f, 0.48f)

    // หัวมังกร + แผงคอ + เขาคู่กิ่ง + หนวด 2 เส้น + ขากรรไกรอ้าคำราม
    val rawAngle = atan2(head.ty, head.tx) * 180f / PI.toFloat()
    val headAngle = lerpF(rawAngle, 14f, sleepW * 0.45f)
    val jawOpen = (standW * 10f + leapW * 13f + callW * 18f + rig.smoothVocal * 10f + bass * 4f) * (1f - sleepW)
    withTransform({
        translate(head.x, head.y)
        rotate(headAngle, Offset.Zero)
    }) {
        drawResonanceRings(Offset(20f, 0f), callW, rig.smoothVocal, rig.movePhase, CreaturePalette.Vermilion, 42f)
        for (k in 0..3) {
            drawFeatherBlade(Offset(-3f, -5f + k * 3.5f), 150f + k * 14f, 19f - k * 1.5f, 5.2f, CreaturePalette.InkCharcoal, if (k % 2 == 0) CreaturePalette.Vermilion else CreaturePalette.LightMist, curve = -2.5f, rig = rig)
        }
        drawPath(Path().apply { moveTo(-2f, -6f); lineTo(-13f, -20f); lineTo(-7f, -13f); lineTo(-16f, -14f) }, CreaturePalette.WarmCream, style = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(Path().apply { moveTo(3f, -7f); lineTo(-6f, -22f); lineTo(-1f, -15f) }, CreaturePalette.IvoryCream, style = Stroke(1.8f, cap = StrokeCap.Round))
        withTransform({ rotate(jawOpen, Offset(0f, 1.5f)) }) {
            drawPath(Path().apply { moveTo(-2f, 2f); lineTo(19f, 4f); lineTo(14f, 8.5f); cubicTo(6f, 10.5f, -2f, 7.5f, -4f, 3f); close() }, CreaturePalette.SlateBlue)
            drawLine(CreaturePalette.IvoryCream, Offset(15f, 4f), Offset(14f, 1f), 1.4f, StrokeCap.Round)
        }
        drawPath(Path().apply { moveTo(-7f, -5f); cubicTo(0f, -13f, 13f, -11f, 23f, -2f); lineTo(20f, 2.2f); cubicTo(10f, 3.2f, 0f, 3.2f, -7f, 1f); close() }, CreaturePalette.InkCharcoal)
        drawLine(CreaturePalette.IvoryCream, Offset(17.5f, 1.4f), Offset(16.5f, 5.4f), 1.4f, StrokeCap.Round)
        val wLag = sin(t * 3.1f) * (5f + callW * 4f)
        drawPath(Path().apply { moveTo(20f, -1f); cubicTo(31f, -4f + wLag * 0.4f, 38f, 4f + wLag, 30f, 13f + wLag) }, CreaturePalette.Vermilion, style = Stroke(1.55f, cap = StrokeCap.Round))
        drawPath(Path().apply { moveTo(18f, -2.5f); cubicTo(26f, -12f, 34f, -8f - wLag * 0.5f, 38f, -1f - wLag * 0.6f) }, CreaturePalette.SoftVermilion, style = Stroke(1.2f, cap = StrokeCap.Round))
        drawExpressiveEye(Offset(8.5f, -4.5f), 3.3f, 2.5f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.Vermilion)
    }
}

// [02] ฮัมมิงเบิร์ด — กระพือปีกเลข 8, แผงคอเหลือบสี, ขนหางแฉก, เงาความเร็วปีก
private fun DrawScope.drawHummingbirdV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val b = rig.breath
    val high = rig.smoothHigh
    val flyW = (rig.flyW + rig.idleW * 0.65f + rig.leapW + rig.callW * 0.7f).coerceIn(0f, 1f)
    val sitW = rig.sitW
    val sleepW = rig.sleepW
    val playW = rig.playW
    val wingFold = (sitW + sleepW).coerceIn(0f, 1f)

    val hoverBob = sin(t * 6.8f) * 3.8f * flyW + sin(t * 3.2f) * 8f * playW
    val bodyAngle = lerpF(-24f, 6f, wingFold) + sin(t * 3.4f) * 2.5f * flyW + rig.leapW * -14f
    val flapFreq = 16.5f + high * 11f + rig.callW * 6f
    val wingFlap = sin(t * flapFreq) * 36f * flyW

    drawOrganicInkFlecks(rig, 56f, count = 5, seed = 2.4f)

    if (playW + rig.callW > 0.25f) {
        val sparkPos = Offset(48f + sin(t * 3f) * 6f, -24f + cos(t * 2.5f) * 5f)
        drawSoftGlow(sparkPos, 11f + high * 5f, CreaturePalette.GoldGlow, (playW + rig.callW) * 0.55f)
        drawCircle(CreaturePalette.PearlCore, 2.0f, sparkPos)
    }

    withTransform({
        translate(0f, hoverBob + b * 1.4f)
        rotate(bodyAngle, Offset.Zero)
    }) {
        if (wingFold > 0.08f) {
            for (dx in listOf(-3f, 4f)) {
                val fy = 24f * wingFold + 12f * (1f - wingFold)
                drawLine(CreaturePalette.DeepInk, Offset(dx, 14f), Offset(dx + 2f, fy), 1.8f, StrokeCap.Round)
                drawLine(CreaturePalette.DeepInk, Offset(dx + 2f, fy), Offset(dx + 8f, fy + 1f), 1.5f, StrokeCap.Round)
            }
        }
        if (flyW > 0.22f) {
            for (g in 1..3) {
                val gAngle = -114f - wingFlap * (1f - g * 0.24f)
                drawFeatherBlade(Offset(0f, -6f), gAngle, 48f, 12f, CreaturePalette.MistGray.copy(alpha = 0.12f * flyW), CreaturePalette.LightMist.copy(alpha = 0.03f), barbCount = 0)
            }
        }
        val backWingRot = lerpF(-118f - wingFlap * 0.85f, 166f, wingFold)
        withTransform({ translate(-4f, -6f); rotate(backWingRot, Offset.Zero) }) {
            for (i in 0..5) {
                drawFeatherBlade(Offset.Zero, i * 7.5f - 12f, 46f - i * 4.5f, 8.6f, CreaturePalette.MistGray, CreaturePalette.InkCharcoal, curve = -2.4f, rig = rig, barbCount = 1)
            }
        }
        val tailSpread = lerpF(20f, 6f, wingFold) + rig.callW * 8f
        for (i in -2..2) {
            drawFeatherBlade(Offset(-18f, 10f), 148f + i * tailSpread * 0.45f, 29f + abs(i) * 3.8f, 5.8f, CreaturePalette.SlateBlue, CreaturePalette.DeepInk, rig = rig, barbCount = 1)
        }
        val torso = Path().apply {
            moveTo(22f, -14f)
            cubicTo(8f, -19f, -15f, -4f, -22f, 13f)
            cubicTo(-3f, 20f + b * 2.2f, 18f, 12f + b * 2f, 24f, -6f)
            close()
        }
        clipPath(torso) {
            drawPath(torso, Brush.linearGradient(listOf(CreaturePalette.SlateTeal, CreaturePalette.SlateBlue, CreaturePalette.DeepNavy), start = Offset(20f, -18f), end = Offset(-20f, 18f)))
            drawOval(CreaturePalette.IvoryCream, Offset(-16f, 0f), Size(38f, 22f))
            for (i in 0..4) {
                drawScaleArc(Offset(-5f + i * 4.5f, 5f + (i % 2) * 3.5f), 4.2f, 15f, CreaturePalette.LightMist.copy(alpha = 0.62f))
            }
            drawDryBrushLines(rig, Offset(18f, -12f), Offset(-14f, 10f), Offset(0.5f, 0.85f), CreaturePalette.DeepInk, 2, 4f, 0.85f)
        }
        val gorget = Path().apply {
            moveTo(24f, -12f); cubicTo(14f, -10f, 10f, 0f, 17f, 6f); cubicTo(24f, 4f, 27f, -4f, 24f, -12f); close()
        }
        clipPath(gorget) {
            drawPath(
                gorget,
                Brush.linearGradient(
                    listOf(CreaturePalette.CrimsonDark, CreaturePalette.Vermilion, if (high > 0.38f || rig.callW > 0.3f) CreaturePalette.GoldGlow else CreaturePalette.SoftVermilion),
                    start = Offset(14f, -10f), end = Offset(24f, 6f)
                )
            )
            for (r in 0..2) {
                for (c in 0..1) {
                    drawScaleArc(Offset(15f + c * 5f, -7f + r * 4.5f), 2.5f, 0f, CreaturePalette.LanternCore.copy(alpha = 0.32f + high * 0.45f), 0.7f)
                }
            }
        }
        val headPos = Offset(lerpF(24f, 15f, sleepW), lerpF(-16f, -12f, sleepW))
        withTransform({ translate(headPos.x, headPos.y); rotate(lerpF(rig.lookY * 8f, -20f, sleepW), Offset.Zero) }) {
            drawResonanceRings(Offset(38f, -2f), rig.callW, rig.smoothVocal, t, CreaturePalette.SoftVermilion, 26f)
            if (rig.callW > 0.25f) {
                val nProg = (t * 0.85f) % 1f
                drawFloatingNoteGlyph(Offset(44f + nProg * 14f, -14f - nProg * 14f), CreaturePalette.Vermilion, (1f - nProg) * rig.callW * 0.85f, 0.78f)
            }
            drawCircle(CreaturePalette.SlateTeal, 9.4f, Offset.Zero)
            drawOval(CreaturePalette.IvoryCream, Offset(-2f, -3f), Size(10f, 6.5f))
            val beakGap = rig.callW * 4.5f + rig.smoothVocal * 3f
            drawPath(Path().apply { moveTo(8f, -2.4f); lineTo(42f, -3.5f - beakGap * 0.5f); lineTo(8f, 0.2f); close() }, CreaturePalette.DeepInk)
            drawPath(Path().apply { moveTo(8f, 0.2f); lineTo(40f, 1.0f + beakGap); lineTo(8f, 2.0f); close() }, CreaturePalette.InkCharcoal)
            drawExpressiveEye(Offset(3.2f, -1.6f), 2.6f, 2.2f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.InkCharcoal)
        }
        val frontWingRot = lerpF(-132f + wingFlap, 150f, wingFold)
        withTransform({ translate(-2f, -2f); rotate(frontWingRot, Offset.Zero) }) {
            for (i in 0..7) {
                drawFeatherBlade(
                    Offset.Zero, i * 6.0f - 12f, 56f - i * 4.8f, 9.4f - i * 0.5f,
                    if (i < 3) CreaturePalette.SlateBlue else CreaturePalette.SlateTeal,
                    CreaturePalette.DeepInk, curve = -3.6f + i * 0.4f, rig = rig, barbCount = 2
                )
            }
        }
    }
}

// [03] จิ้งจอกเก้าหาง — 9 หางพริ้วอิสระ, ขา 2-Bone IK (เดิน/นั่ง/ยืน/นอน/กระโจน/เล่นลูกไฟ/หอน)
private fun DrawScope.drawKitsuneV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val g = rig.gaitPhase
    val b = rig.breath
    val standW = rig.standW + rig.idleW * 0.55f
    val sitW = rig.sitW
    val sleepW = rig.sleepW
    val walkW = rig.walkW
    val leapW = rig.leapW
    val playW = rig.playW
    val callW = rig.callW
    val sumW = (standW + sitW + sleepW + walkW + leapW + playW + callW).coerceAtLeast(0.001f)
    val mid = rig.smoothMid
    val high = rig.smoothHigh

    drawOrganicInkFlecks(rig, 72f, count = 11, seed = 3.6f)

    // แผงหาง 9 หาง (แยกสีและเฟสหน่วงทุกเส้น + ไฟจิ้งจอก kitsunebi)
    for (i in 0 until 9) {
        val ratio = (i - 4) / 4f
        val baseAngle = (
            (-146f + ratio * 52f) * (standW + leapW + callW) +
            (-136f + ratio * 48f) * walkW +
            (-130f + ratio * 40f) * sitW +
            (-120f + ratio * 58f) * playW +
            (30f + ratio * 22f) * sleepW
        ) / sumW + sin(t * 2.2f + i * 0.58f) * (6.5f + mid * 7f) * (1f - sleepW * 0.75f)
        val tailRoot = Offset(lerpF(-18f, -12f, sitW + sleepW), lerpF(4f, 18f, sitW * 0.6f + sleepW))
        val tailLen = (64f - abs(ratio) * 14f) * lerpF(1f, 0.76f, sleepW) * (1f + callW * 0.14f)
        val fillCol = when (i % 3) {
            0 -> CreaturePalette.InkCharcoal
            1 -> CreaturePalette.MistGray
            else -> CreaturePalette.LightMist
        }
        val lag = sin(t * 2.6f + i * 0.72f) * (6.5f + mid * 5.5f) * (1f - sleepW * 0.8f)
        withTransform({ translate(tailRoot.x, tailRoot.y); rotate(baseAngle, Offset.Zero) }) {
            val tail = Path().apply {
                moveTo(0f, -2.5f)
                cubicTo(tailLen * 0.36f, -16f, tailLen * 0.76f, -12f + lag, tailLen, lag * 0.4f)
                cubicTo(tailLen * 0.72f, 13f + lag * 0.4f, tailLen * 0.30f, 11f, 0f, 3.2f)
                close()
            }
            clipPath(tail) {
                drawPath(tail, fillCol)
                drawDryBrushLines(rig, Offset(6f, 0f), Offset(tailLen * 0.90f, lag * 0.3f), Offset(0f, 1f), CreaturePalette.IvoryCream, 2, 3.5f, 1.0f)
                drawCircle(CreaturePalette.Vermilion, tailLen * 0.28f, Offset(tailLen * 0.95f, lag * 0.3f))
            }
            drawGoldAccent(rig, tail, 0.7f, 0.42f)
        }
        if (i % 2 == 0 && sleepW < 0.55f) {
            val rad = baseAngle * PI.toFloat() / 180f
            val wispPos = Offset(
                tailRoot.x + cos(rad) * (tailLen + 11f),
                tailRoot.y + sin(rad) * (tailLen + 11f) + sin(t * 3.5f + i) * 4f
            )
            val wAlpha = (1f - sleepW) * (0.28f + callW * 0.42f + leapW * 0.38f + high * 0.28f)
            drawSoftGlow(wispPos, 7.5f + high * 4f + callW * 4f, CreaturePalette.SoftVermilion, wAlpha)
            drawCircle(CreaturePalette.PearlCore.copy(alpha = wAlpha.coerceAtMost(0.92f)), 1.9f, wispPos)
        }
    }

    // ค่าชดเชยลำตัวตามท่าทาง (จูนเท้าให้แตะ y = 30f แม่นยำทั้งยืน/นั่ง/เดิน/นอน)
    val torsoTilt = (-26f * leapW - 14f * sitW - 16f * callW + 8f * sleepW) / sumW
    val torsoY = lerpF(4f, 18f, sleepW) - 10f * leapW + 5f * sitW + sin(g * 2f) * 2.2f * walkW
    val breathe = b * lerpF(1.6f, 2.8f, sleepW)

    if (playW > 0.25f) {
        val orb = Offset(38f + sin(t * 3.4f) * 6f, 16f + cos(t * 3.4f) * 4f)
        drawSoftGlow(orb, 11f, CreaturePalette.GoldGlow, playW * 0.6f)
        drawCircle(CreaturePalette.PearlCore, 3.2f, orb)
    }

    withTransform({ translate(0f, torsoY); rotate(torsoTilt, Offset.Zero) }) {
        val rearHip = Offset(-15f, 6f)
        val rearTarg = when {
            sleepW > 0.55f -> Offset(6f, 11f)
            sitW > 0.5f    -> Offset(0f, 21f)
            leapW > 0.5f   -> Offset(-34f, 22f)
            walkW > 0.4f   -> Offset(-14f + sin(g + PI.toFloat()) * 14f, 26f - max(0f, -cos(g + PI.toFloat())) * 7f)
            else           -> Offset(-14f, 26f)
        }
        val rearIK = solveTwoBoneIK(rearHip, rearTarg, 15f, 15f, bendDir = -1f)
        drawLine(CreaturePalette.DeepInk, rearHip, rearIK.mid, 6.4f, StrokeCap.Round)
        drawLine(CreaturePalette.InkCharcoal, rearIK.mid, rearIK.end, 5.0f, StrokeCap.Round)
        drawCircle(CreaturePalette.IvoryCream, 2.4f, rearIK.end)

        val frontHip = Offset(15f, 4f)
        val frontTarg1 = when {
            sleepW > 0.55f -> Offset(28f, 11f)
            playW > 0.5f   -> Offset(34f, 10f + sin(t * 5f) * 6f)
            sitW > 0.5f    -> Offset(18f, 21f)
            leapW > 0.5f   -> Offset(38f, -10f)
            walkW > 0.4f   -> Offset(18f + sin(g) * 14f, 26f - max(0f, -cos(g)) * 7f)
            else           -> Offset(19f, 26f)
        }
        val frontIK1 = solveTwoBoneIK(frontHip, frontTarg1, 14.5f, 14.5f, bendDir = 1f)
        drawLine(CreaturePalette.InkCharcoal, frontHip, frontIK1.mid, 5.5f, StrokeCap.Round)
        drawLine(CreaturePalette.DeepInk, frontIK1.mid, frontIK1.end, 4.4f, StrokeCap.Round)
        drawCircle(CreaturePalette.IvoryCream, 2.2f, frontIK1.end)

        val frontTarg2 = Offset(frontTarg1.x - (if (walkW > 0.4f) sin(g) * 20f else -6f), frontTarg1.y + (if (playW > 0.5f) 14f else 0f))
        val frontIK2 = solveTwoBoneIK(Offset(19f, 4f), frontTarg2, 14f, 14f, bendDir = 1f)
        drawLine(CreaturePalette.SoftInk, Offset(19f, 4f), frontIK2.mid, 4.6f, StrokeCap.Round)
        drawLine(CreaturePalette.InkCharcoal, frontIK2.mid, frontIK2.end, 3.8f, StrokeCap.Round)

        val body = Path().apply {
            moveTo(22f, -10f - breathe * 0.4f)
            cubicTo(8f, -16f - breathe, -14f, -8f, -24f, 8f)
            cubicTo(-12f, 20f + breathe, 14f, 16f + breathe, 24f, 4f)
            close()
        }
        drawPath(body, CreaturePalette.InkCharcoal)
        val chest = Path().apply {
            moveTo(22f, -8f); cubicTo(14f, 4f, 4f, 10f, -6f, 11f); cubicTo(8f, 20f + breathe, 24f, 12f + breathe, 27f, -4f); close()
        }
        drawPath(chest, CreaturePalette.IvoryCream)
        for (k in 0..3) {
            drawFurTuft(Offset(18f - k * 3.2f, 0f + k * 3.5f), 146f + k * 6f, 9.5f, 3.8f, CreaturePalette.IvoryCream)
        }
        drawGoldAccent(rig, body, 0.7f, 0.38f)

        val headOffset = Offset(lerpF(26f, 22f, sleepW), lerpF(-14f, 6f, sleepW) - callW * 5f)
        val headRot = lerpF(rig.lookY * 6f, 18f, sleepW) - 10f * leapW - 32f * callW
        withTransform({ translate(headOffset.x, headOffset.y); rotate(headRot, Offset.Zero) }) {
            drawResonanceRings(Offset(26f, 2f), callW, rig.smoothVocal, t, CreaturePalette.SoftVermilion, 36f)
            withTransform({ rotate(-rig.earTwitchL * 12f, Offset(-4f, -4f)) }) {
                drawPath(Path().apply { moveTo(-7f, -2f); lineTo(-11f, -26f); lineTo(2f, -9f); close() }, CreaturePalette.InkCharcoal)
                drawPath(Path().apply { moveTo(-7f, -6f); lineTo(-9f, -21f); lineTo(-1f, -10f); close() }, CreaturePalette.Vermilion)
            }
            withTransform({ rotate(rig.earTwitchR * 9f, Offset(8f, -4f)) }) {
                drawPath(Path().apply { moveTo(4f, -8f); lineTo(12f, -25f); lineTo(14f, -4f); close() }, CreaturePalette.DeepInk)
                drawPath(Path().apply { moveTo(7f, -8f); lineTo(11f, -20f); lineTo(12f, -7f); close() }, CreaturePalette.Vermilion)
            }
            drawPath(Path().apply { moveTo(-8f, -2f); cubicTo(0f, -12f, 14f, -10f, 18f, -2f); lineTo(29f, 4f); cubicTo(16f, 10f, 2f, 9f, -8f, 4f); close() }, CreaturePalette.InkCharcoal)
            drawPath(Path().apply { moveTo(2f, 3f); lineTo(27f, 4f); cubicTo(16f, 10f, 6f, 10f, -2f, 6f); close() }, CreaturePalette.IvoryCream)
            if (callW > 0.25f) {
                drawLine(CreaturePalette.Vermilion, Offset(18f, 6f), Offset(26f, 6.5f + callW * 3f), 2.2f, StrokeCap.Round)
            }
            drawCircle(CreaturePalette.DeepInk, 1.9f, Offset(28f, 3.8f))
            drawExpressiveEye(Offset(10f, -1f), 3.7f, 2.0f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.Vermilion, tiltDeg = -14f, happySmile = playW * 0.6f)
            drawCircle(CreaturePalette.Vermilion, 1.4f, Offset(6f, -5.8f))
        }
    }
}

// [04] วาฬแสงดาว — แกนหลัง 26 จุด, ริ้วคอ 10 เส้น, กลุ่มดาวกระพริบ, ฟองน้ำ/กระโดดพ่นน้ำ
private fun DrawScope.drawWhaleV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val b = rig.breath
    val high = rig.smoothHigh
    val swimW = rig.swimW
    val sleepW = rig.sleepW
    val leapW = rig.leapW
    val callW = rig.callW
    val playW = rig.playW
    val count = 26

    val raw = List(count) { i ->
        val u = i.toFloat() / (count - 1).toFloat()
        val tailWeight = (1f - u) * (1f - u)
        val x = lerpF(-68f, 66f, u)
        val y = sin(t * 2.2f - u * 2.8f) * (10f * swimW + 3f * rig.idleW + 1.8f * sleepW) * tailWeight -
            sin(u * PI.toFloat()) * (14f * leapW)
        Offset(x, y)
    }
    val nodes = buildSpineNodes(raw) { u ->
        when {
            u < 0.25f -> lerpF(3.5f, 11.5f, u / 0.25f)
            u < 0.72f -> lerpF(11.5f, 22.0f, sin(((u - 0.25f) / 0.47f) * (PI.toFloat() * 0.5f)))
            else      -> lerpF(22.0f, 8.5f, (u - 0.72f) / 0.28f)
        } * (1f + b * 0.045f)
    }

    val tilt = lerpF(0f, -12f, sleepW) - 24f * leapW + sin(t * 1.3f) * 3.5f * swimW
    val bob = sin(t * 1.4f) * (4f + swimW * 3.5f) - leapW * 12f

    val bubbleCount = if (callW > 0.3f || playW > 0.3f) 6 else 4
    if (sleepW < 0.85f) {
        for (i in 0 until bubbleCount) {
            val cycle = (t * 0.46f + i * (1f / bubbleCount)) % 1f
            drawMicroDroplet(
                Offset(36f - cycle * 16f + sin(t * 2f + i) * 3.5f, -24f - cycle * (38f + callW * 16f)),
                1.5f + cycle * 3.0f,
                alpha = (1f - cycle) * lerpF(0.8f, 0.35f, sleepW)
            )
        }
    }

    withTransform({ translate(0f, bob); rotate(tilt, Offset.Zero) }) {
        drawResonanceRings(Offset(32f, -6f), callW, rig.smoothVocal, t, CreaturePalette.LightMist, 52f)
        val tail = nodes.first()
        val tailDeg = atan2(-tail.ty, -tail.tx) * 180f / PI.toFloat()
        withTransform({ translate(tail.x, tail.y); rotate(tailDeg, Offset.Zero) }) {
            drawPath(
                Path().apply {
                    moveTo(0f, 0f)
                    cubicTo(10f, -18f, 24f, -30f, 20f, -32f)
                    cubicTo(8f, -18f, 4f, -6f, 2f, 0f)
                    cubicTo(4f, 6f, 8f, 18f, 20f, 32f)
                    cubicTo(24f, 30f, 10f, 18f, 0f, 0f)
                    close()
                },
                CreaturePalette.DeepInk
            )
        }
        val bodyPath = buildRibbonPath(nodes)
        clipPath(bodyPath) {
            drawPath(bodyPath, Brush.linearGradient(listOf(CreaturePalette.DeepNavy, CreaturePalette.SlateBlue, CreaturePalette.SlateTeal), Offset(0f, -26f), Offset(0f, 26f)))
            val belly = Path().apply {
                moveTo(nodes[8].x, nodes[8].y + 4f)
                for (i in 9..nodes.lastIndex) lineTo(nodes[i].x, nodes[i].y + nodes[i].radius * 0.14f)
                for (i in nodes.lastIndex downTo 8) lineTo(nodes[i].x, nodes[i].y + nodes[i].radius + 4f)
                close()
            }
            drawPath(belly, CreaturePalette.IvoryCream)
            for (g in 0..9) {
                val uStart = 0.56f + g * 0.015f
                val i0 = (uStart * (count - 1)).toInt().coerceIn(0, count - 1)
                val i1 = count - 1
                val yOff = g * 2.1f + b * (g * 0.16f)
                drawLine(CreaturePalette.MistGray.copy(alpha = 0.62f), Offset(nodes[i0].x, nodes[i0].y + yOff), Offset(nodes[i1].x - 4f, nodes[i1].y + yOff * 0.5f), 0.85f)
            }
            val starAlpha = lerpF(0.88f, 0.22f, sleepW) * (1f + callW * 0.25f)
            val starIdx = listOf(5, 9, 12, 16, 20, 14)
            val stars = starIdx.mapIndexed { k, idx ->
                val p = nodes[idx]
                Offset(p.x, p.y - p.radius * (if (k % 2 == 0) 0.48f else 0.26f))
            }
            val starCol = if (rig.surfaceStyle == CreatureSurfaceStyle.MAKI_E_GOLD) CreaturePalette.GoldGlow else CreaturePalette.PearlCore
            for (i in 0 until stars.lastIndex) {
                drawLine(starCol.copy(alpha = starAlpha * 0.52f), stars[i], stars[i + 1], 0.9f)
            }
            stars.forEachIndexed { idx, s ->
                val tw = 1.5f + (sin(t * 4.4f + idx * 1.2f) * 0.5f + 0.5f) * (1.2f + high * 1.8f + callW * 1.4f)
                drawSoftGlow(s, tw * 3.2f, starCol, starAlpha * 0.36f)
                drawCircle(starCol.copy(alpha = starAlpha), tw * 0.65f, s)
            }
            drawDryBrushLines(rig, Offset(nodes[4].x, nodes[4].y - 6f), Offset(nodes[20].x, nodes[20].y - 8f), Offset(0f, 1f), CreaturePalette.DeepInk, 3, 6f, 1.0f)
        }
        drawGoldAccent(rig, bodyPath, 0.85f, 0.42f)
        for (k in 0..3) {
            val p = nodes[21 + k]
            drawCircle(CreaturePalette.LightMist.copy(alpha = 0.65f), 1.3f, Offset(p.x, p.y - p.radius * 0.72f))
        }
        val finNode = nodes[17]
        val finWave = sin(t * 1.9f) * (9f + swimW * 7f) - sleepW * 12f
        withTransform({ translate(finNode.x, finNode.y + finNode.radius * 0.55f); rotate(finWave, Offset.Zero) }) {
            drawPath(
                Path().apply {
                    moveTo(0f, 0f); cubicTo(-14f, 15f, -28f, 26f, -30f, 22f); cubicTo(-21f, 11f, -10f, 0f, 0f, 0f); close()
                },
                CreaturePalette.SlateBlue
            )
            drawCircle(CreaturePalette.LightMist.copy(alpha = 0.65f), 1.2f, Offset(-16f, 12f))
            drawCircle(CreaturePalette.LightMist.copy(alpha = 0.65f), 1.0f, Offset(-23f, 17f))
        }
        val eyeNode = nodes[22]
        drawExpressiveEye(Offset(eyeNode.x, eyeNode.y - 2f), 2.5f, 2.0f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.InkCharcoal)
    }
}

// [05] แมงกะพรุนคู่ — ร่มซ้อนโปร่งใสหลายชั้น, ท่อแกนใน, หนวดขอบ 10 เส้น + หนวดแขน 3 เส้นหน่วงจังหวะ
private fun DrawScope.drawJellyfishPairV2(rig: CreatureRigState) {
    drawOrganicInkFlecks(rig, 68f, count = 6, seed = 5.2f)
    drawOneJellyV2(rig, Offset(-26f, -14f), 1.0f, phase = 0f, tintBell = CreaturePalette.LightMist)
    drawOneJellyV2(rig, Offset(28f, 6f), 0.78f, phase = 1.9f, tintBell = CreaturePalette.PaleWash)
}

private fun DrawScope.drawOneJellyV2(rig: CreatureRigState, basePos: Offset, s: Float, phase: Float, tintBell: Color) {
    val t = rig.movePhase
    val mid = rig.smoothMid
    val high = rig.smoothHigh
    val sleepW = rig.sleepW
    val callW = rig.callW
    val playW = rig.playW
    val pulse = sin(t * lerpF(2.7f, 1.0f, sleepW) + phase)
    val lift = -pulse * lerpF(8.5f, 2f, sleepW) + sin(t * 1.4f + phase) * 5f * playW
    val widen = 1f + pulse * lerpF(0.12f, 0.03f, sleepW)
    val squash = 1f - pulse * lerpF(0.08f, 0.02f, sleepW)
    val swayTilt = sin(t * 1.3f + phase) * (8f + playW * 12f)

    withTransform({
        translate(basePos.x, basePos.y + lift)
        rotate(swayTilt, Offset.Zero)
        scale(s, s, Offset.Zero)
    }) {
        drawResonanceRings(Offset(0f, -8f), callW, rig.smoothVocal, t + phase * 0.2f, CreaturePalette.SoftVermilion, 38f)
        for (i in 0..9) {
            val sx = lerpF(-21f, 21f, i / 9f) * widen
            val isRed = i % 3 == 0
            val len = 52f + (i % 3) * 9f
            val l1 = sin(t * 2.8f + phase + i * 0.65f - 0.8f) * (6f + mid * 7f) * (1f - sleepW * 0.72f)
            val l2 = sin(t * 2.8f + phase + i * 0.65f - 1.9f) * (10f + mid * 10f) * (1f - sleepW * 0.72f)
            drawPath(
                Path().apply { moveTo(sx, 2f); cubicTo(sx + l1, len * 0.34f, sx - l1 * 0.6f, len * 0.68f, sx + l2, len) },
                if (isRed) CreaturePalette.Vermilion.copy(alpha = 0.78f) else CreaturePalette.InkCharcoal.copy(alpha = 0.56f),
                style = Stroke(1.3f + (if (isRed) 0.3f else 0f), cap = StrokeCap.Round)
            )
        }
        for (i in -1..1) {
            val sx = i * 6.5f
            val wave = sin(t * 2.5f + phase + i * 1.1f - 1.0f) * 6.5f * (1f - sleepW * 0.7f)
            drawPath(
                Path().apply { moveTo(sx, 1f); cubicTo(sx + wave, 14f, sx - wave, 28f, sx + wave * 0.7f, 40f) },
                CreaturePalette.SoftVermilion.copy(alpha = 0.55f),
                style = Stroke(3.6f, cap = StrokeCap.Round)
            )
        }
        val bw = 24f * widen
        val bh = 28f * squash
        val bell = Path().apply {
            moveTo(-bw, 2f)
            cubicTo(-bw * 1.06f, -bh, bw * 1.06f, -bh, bw, 2f)
            cubicTo(bw * 0.45f, 7.5f, -bw * 0.45f, 7.5f, -bw, 2f)
            close()
        }
        val glowAlpha = lerpF(0.28f + high * 0.22f + callW * 0.34f, 0.12f, sleepW)
        drawSoftGlow(Offset(0f, -bh * 0.38f), bw * 1.55f, if (callW > 0.3f) CreaturePalette.SoftVermilion else tintBell, glowAlpha)
        clipPath(bell) {
            drawPath(bell, Brush.verticalGradient(listOf(tintBell.copy(alpha = 0.94f), CreaturePalette.SlateBlue.copy(alpha = 0.48f))))
            for (r in -2..2) {
                drawPath(
                    Path().apply { moveTo(0f, -bh * 0.78f); cubicTo(r * 7f, -bh * 0.4f, r * 9.5f * widen, -4f, r * 9.5f * widen, 3f) },
                    CreaturePalette.IvoryCream.copy(alpha = 0.46f),
                    style = Stroke(1.0f)
                )
            }
            drawOval(CreaturePalette.SoftVermilion.copy(alpha = 0.42f + high * 0.3f), Offset(-9f, -14f), Size(18f, 9f))
            drawLine(CreaturePalette.Vermilion.copy(alpha = lerpF(0.92f, 0.38f, sleepW)), Offset(-bw, 1.8f), Offset(bw, 1.8f), 3.6f, StrokeCap.Round)
            listOf(Offset(-10f, -10f), Offset(-2f, -15f), Offset(8f, -11f), Offset(2f, -5f)).forEach {
                drawCircle(CreaturePalette.PearlCore.copy(alpha = 0.85f), 1.6f, it)
            }
        }
        drawPath(bell, CreaturePalette.MistGray.copy(alpha = 0.65f), style = Stroke(1.2f))
        drawGoldAccent(rig, bell, 0.8f, 0.55f)
    }
}

// [06] ปลาคราฟ — แกนหลัง 22 ข้อ S-curve, ลายโคฮากุติดกระดูก, ครีบพัดโปร่งมีก้าน, วงน้ำ
private fun DrawScope.drawKoiV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val b = rig.breath
    val bass = rig.smoothBass
    val swimW = rig.swimW
    val sleepW = rig.sleepW
    val leapW = rig.leapW
    val playW = rig.playW
    val callW = rig.callW
    val count = 22

    val waveAmp = (11.5f + bass * 4f) * (swimW + leapW * 1.15f + playW * 0.9f) + 4f * rig.idleW + 1.5f * sleepW
    val raw = List(count) { i ->
        val u = i.toFloat() / (count - 1).toFloat()
        val tailWt = (1f - u) * (1f - u)
        val x = lerpF(-56f, 49f, u)
        val y = sin(t * 4.2f - u * 4.4f) * waveAmp * tailWt - sin(u * PI.toFloat()) * 16f * leapW
        Offset(x, y)
    }
    val nodes = buildSpineNodes(raw) { u ->
        when {
            u < 0.25f -> lerpF(3.0f, 9.6f, u / 0.25f)
            u < 0.72f -> lerpF(9.6f, 16.8f, sin(((u - 0.25f) / 0.47f) * (PI.toFloat() * 0.5f)))
            else      -> lerpF(16.8f, 4.4f, (u - 0.72f) / 0.28f)
        } * (1f + b * 0.042f)
    }

    drawOrganicInkFlecks(rig, 62f, count = 6, seed = 6.3f)

    if (sleepW < 0.55f) {
        val ringCount = if (playW > 0.3f || callW > 0.3f) 3 else 2
        for (r in 0 until ringCount) {
            val prog = (t * 0.42f + r.toFloat() / ringCount) % 1f
            drawOval(
                CreaturePalette.MistGray.copy(alpha = (1f - prog) * (0.35f + callW * 0.22f)),
                Offset(-34f - prog * 40f, -14f - prog * 20f),
                Size(68f + prog * 80f, 28f + prog * 40f),
                style = Stroke(1.0f)
            )
        }
    }

    val pecNode = nodes[14]
    val pecDeg = atan2(pecNode.ty, pecNode.tx) * 180f / PI.toFloat()
    val pecWave = sin(t * 3.8f) * (14f * swimW + 5f * rig.idleW)
    for (side in listOf(-1f, 1f)) {
        withTransform({
            translate(pecNode.x + pecNode.nx * side * (pecNode.radius - 2f), pecNode.y + pecNode.ny * side * (pecNode.radius - 2f))
            rotate(pecDeg + side * (112f + pecWave), Offset.Zero)
        }) {
            val fin = Path().apply { moveTo(0f, 0f); cubicTo(12f, -10f, 25f, -6f, 27f, 6f); cubicTo(18f, 13f, 6f, 8f, 0f, 0f); close() }
            drawPath(fin, CreaturePalette.LightMist.copy(alpha = 0.80f))
            for (k in 0..4) drawLine(CreaturePalette.MistGray.copy(alpha = 0.65f), Offset.Zero, Offset(24f - k * 2f, -6f + k * 4.2f), 0.7f)
        }
    }

    val tail = nodes.first()
    val tailDeg = atan2(-tail.ty, -tail.tx) * 180f / PI.toFloat()
    withTransform({ translate(tail.x, tail.y); rotate(tailDeg, Offset.Zero) }) {
        val fan = Path().apply {
            moveTo(0f, 0f); cubicTo(12f, -18f, 28f, -22f, 32f, -10f)
            cubicTo(19f, -2f, 19f, 2f, 32f, 10f); cubicTo(28f, 22f, 12f, 18f, 0f, 0f); close()
        }
        drawPath(fan, CreaturePalette.PaleWash.copy(alpha = 0.88f))
        for (ray in -3..3) drawLine(CreaturePalette.MistGray.copy(alpha = 0.62f), Offset.Zero, Offset(28f - abs(ray) * 1.5f, ray * 4.8f), 0.72f)
        drawGoldAccent(rig, fan, 0.7f, 0.45f)
    }

    val bodyPath = buildRibbonPath(nodes)
    clipPath(bodyPath) {
        drawPath(bodyPath, CreaturePalette.IvoryCream)
        drawCircle(CreaturePalette.Vermilion, 11.2f, Offset(nodes[17].x, nodes[17].y - 3f))
        drawCircle(CreaturePalette.Vermilion, 12.6f, Offset(nodes[10].x, nodes[10].y + 2f))
        drawCircle(CreaturePalette.Vermilion, 8.0f, Offset(nodes[4].x, nodes[4].y - 1f))
        drawCircle(CreaturePalette.InkCharcoal, 4.8f, Offset(nodes[13].x, nodes[13].y + 5f))
        drawCircle(CreaturePalette.InkCharcoal, 3.6f, Offset(nodes[7].x, nodes[7].y - 4f))
        for (i in 4..17 step 2) {
            val p = nodes[i]
            val d = atan2(p.ty, p.tx) * 180f / PI.toFloat()
            drawScaleArc(Offset(p.x, p.y), 4.8f, d, CreaturePalette.MistGray.copy(alpha = 0.36f), 0.75f)
        }
        val gill = nodes[17]
        val gd = atan2(gill.ty, gill.tx) * 180f / PI.toFloat()
        drawScaleArc(Offset(gill.x, gill.y), 9.5f + b * 1.4f, gd + 180f, CreaturePalette.SoftVermilion.copy(alpha = 0.45f), 1.1f)
    }
    drawPath(bodyPath, CreaturePalette.MistGray.copy(alpha = 0.52f), style = Stroke(1.0f))
    drawGoldAccent(rig, bodyPath, 0.75f, 0.42f)

    val head = nodes.last()
    val headDeg = atan2(head.ty, head.tx) * 180f / PI.toFloat()
    withTransform({ translate(head.x, head.y); rotate(headDeg, Offset.Zero) }) {
        val barbelSway = sin(t * 3.5f) * 2.8f
        drawPath(Path().apply { moveTo(2f, -3f); cubicTo(8f, -6f, 10f, -10f + barbelSway, 12f, -12f + barbelSway) }, CreaturePalette.SoftVermilion, style = Stroke(1.3f, cap = StrokeCap.Round))
        drawPath(Path().apply { moveTo(2f, 3f); cubicTo(8f, 6f, 10f, 10f - barbelSway, 12f, 12f - barbelSway) }, CreaturePalette.SoftVermilion, style = Stroke(1.3f, cap = StrokeCap.Round))
        drawExpressiveEye(Offset(-6f, -5f), 2.3f, 2.0f, rig.blinkAmount, sleepW, irisColor = CreaturePalette.InkCharcoal)
        drawExpressiveEye(Offset(-6f, 5f), 2.3f, 2.0f, rig.blinkAmount, sleepW, irisColor = CreaturePalette.InkCharcoal)
    }
}

// [07] ฟินิกซ์ (Hō-ō) — ปีกแยก 3 ชั้น, หางริบบิ้น 7 เส้นตาแวว, เกล็ดทองหน้าอก, ละอองไฟ
private fun DrawScope.drawPhoenixV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val b = rig.breath
    val bass = rig.smoothBass
    val high = rig.smoothHigh
    val flyW = rig.flyW + rig.leapW * 0.9f
    val standW = rig.standW
    val sitW = rig.sitW
    val sleepW = rig.sleepW
    val callW = rig.callW
    val playW = rig.playW
    val wingSpread = (flyW + standW * 0.92f + callW).coerceIn(0f, 1f)
    val flap = sin(t * 3.4f) * (16f + bass * 8f) * flyW.coerceAtMost(1f)

    drawOrganicInkFlecks(rig, 72f, count = 8, seed = 7.4f)

    val tailColors = listOf(
        CreaturePalette.Vermilion, CreaturePalette.InkCharcoal, CreaturePalette.MistGray,
        CreaturePalette.SlateBlue, CreaturePalette.CrimsonDark, CreaturePalette.MistGray, CreaturePalette.Vermilion
    )
    for (i in 0..6) {
        val u = (i - 3) / 3f
        val sway = sin(t * 2.2f + i * 0.78f) * (11f + bass * 6f) * (1f - sleepW * 0.72f)
        val endX = u * 28f - 8f + sway
        val endY = lerpF(64f, 44f, sleepW) + abs(u) * 8f
        drawPath(
            Path().apply { moveTo(-3f + u * 2.5f, 10f); cubicTo(u * 14f - 6f, 28f, endX - sway * 0.6f, 46f, endX, endY) },
            tailColors[i],
            style = Stroke(3.2f - abs(u) * 0.55f, cap = StrokeCap.Round)
        )
        drawCircle(CreaturePalette.IvoryCream, 4.8f, Offset(endX, endY))
        drawCircle(CreaturePalette.Vermilion, 3.0f, Offset(endX, endY))
        drawCircle(CreaturePalette.GoldGlow, 1.5f, Offset(endX, endY))
        if ((high > 0.35f || callW > 0.3f) && sleepW < 0.4f) {
            drawSoftGlow(Offset(endX, endY), 10f + high * 6f + callW * 5f, CreaturePalette.GoldGlow, 0.36f + high * 0.25f)
        }
    }

    if (sleepW < 0.45f) {
        for (k in 0..6) {
            val side = if (k % 2 == 0) -1f else 1f
            val px = side * (32f + k * 7f) + sin(t * 2.8f + k) * 6f
            val py = -20f - ((t * 20f + k * 12f) % 48f)
            drawSoftGlow(Offset(px, py), 4.5f + high * 3f, CreaturePalette.SoftVermilion, (1f - sleepW) * (0.28f + callW * 0.35f))
        }
    }

    val lAng = lerpF(158f, -138f - flap, wingSpread)
    val rAng = lerpF(22f, -24f + flap, wingSpread)
    for ((ang, mirror) in listOf(Pair(lAng, -1f), Pair(rAng, 1f))) {
        withTransform({ translate(mirror * 4f, -4f); rotate(ang, Offset.Zero) }) {
            for (i in 0..6) {
                drawFeatherBlade(
                    Offset.Zero, i * 8f * mirror - 14f * mirror, 60f - i * 6.0f, 11.2f - i * 0.6f,
                    if (i % 2 == 0) CreaturePalette.InkCharcoal else CreaturePalette.SlateBlue,
                    if (i < 3) CreaturePalette.Vermilion else CreaturePalette.LightMist,
                    curve = -4f * mirror, rig = rig
                )
            }
            for (i in 0..4) {
                drawFeatherBlade(Offset.Zero, i * 10f * mirror - 10f * mirror, 30f - i * 2.2f, 8.6f, CreaturePalette.Vermilion, CreaturePalette.GoldGlow, rig = rig, barbCount = 1)
            }
        }
    }

    val bodyShiftY = lerpF(0f, 12f, sitW + sleepW) + b * 1.4f
    withTransform({ translate(0f, bodyShiftY) }) {
        val body = Path().apply {
            moveTo(-11f, 16f); cubicTo(-8f, -4f, 6f, -18f, 18f, -26f); cubicTo(19f, -10f, 12f, 10f, -11f, 16f); close()
        }
        clipPath(body) {
            drawPath(body, Brush.linearGradient(listOf(CreaturePalette.InkCharcoal, CreaturePalette.SlateBlue, CreaturePalette.DeepNavy), Offset(18f, -26f), Offset(-12f, 16f)))
            for (r in 0..3) {
                for (c in -1..1) drawScaleArc(Offset(2f + c * 5f, -8f + r * 6f), 3.6f, 65f, CreaturePalette.GoldGlow.copy(alpha = 0.44f + high * 0.25f))
            }
        }
        drawGoldAccent(rig, body, 0.75f, 0.48f)

        val headY = lerpF(-26f, -14f, sleepW)
        val headRot = lerpF(rig.lookY * 6f, 22f, sleepW) + sin(t * 2.8f) * 14f * playW
        withTransform({ translate(18f, headY); rotate(headRot, Offset.Zero) }) {
            drawResonanceRings(Offset(14f, 0f), callW, rig.smoothVocal, t, CreaturePalette.GoldGlow, 40f)
            for (c in 0..2) drawFeatherBlade(Offset(-2f, -3f), -138f - c * 18f, 17f + c * 2.5f, 4.4f, CreaturePalette.Vermilion, CreaturePalette.GoldGlow, curve = -3f, rig = rig, barbCount = 1)
            drawCircle(CreaturePalette.InkCharcoal, 6.4f, Offset.Zero)
            val gap = callW * 4f + rig.smoothVocal * 2.5f
            drawPath(Path().apply { moveTo(5f, -2f); lineTo(15f, -0.5f - gap * 0.5f); lineTo(5f, 1f); close() }, CreaturePalette.Vermilion)
            drawPath(Path().apply { moveTo(5f, 1f); lineTo(14f, 2f + gap); lineTo(5f, 3.2f); close() }, CreaturePalette.CrimsonDark)
            drawExpressiveEye(Offset(2f, -1f), 2.3f, 1.9f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.GoldGlow)
        }
    }
}

// [08] แมวหูฟัง (ไม่มีหูฟัง)
private fun DrawScope.drawCatV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val g = rig.gaitPhase
    val b = rig.breath
    val mid = rig.smoothMid
    val high = rig.smoothHigh
    val beat = rig.smoothBeat
    val vocal = rig.smoothVocal
    val sitW = rig.sitW
    val standW = rig.standW
    val walkW = rig.walkW
    val sleepW = rig.sleepW
    val playW = rig.playW
    val callW = rig.callW
    val leapW = rig.leapW
    val idleW = rig.idleW

    drawOrganicInkFlecks(rig, 62f, count = 6, seed = 8.8f)

    val grooveX = sin(t * 2.2f) * (2.6f + mid * 4.2f) * (sitW + idleW + callW)
    val grooveTilt = sin(t * 2.2f) * (4.0f + mid * 4.2f) * (sitW + idleW) + rig.lookX * 6f * standW
    val beatBob = beat * 4.0f * (sitW + idleW + callW) + b * 1.4f

    // 1) หางตัว S ปลายแดงชาด
    val tailWave = sin(t * 2.2f) * (5.5f + mid * 5f) * (1f - sleepW * 0.72f)
    val tailPath = Path().apply {
        if (sleepW > 0.55f) {
            moveTo(-22f, 22f); cubicTo(-34f, 34f, 18f, 38f, 34f, 22f)
        } else {
            val lift = (standW + walkW + callW) * 18f + leapW * 12f
            moveTo(-16f, 24f - standW * 8f)
            cubicTo(-46f, 22f - lift, -50f + tailWave, -14f - lift, -33f + tailWave, -30f - lift)
        }
    }
    drawPath(tailPath, CreaturePalette.SlateBlue, style = Stroke(7.4f, cap = StrokeCap.Round))
    drawGoldAccent(rig, tailPath, 0.85f, 0.45f)
    val tailTip = if (sleepW > 0.55f) Offset(34f, 22f) else Offset(-33f + tailWave, -30f - ((standW + walkW + callW) * 18f + leapW * 12f))
    drawCircle(CreaturePalette.Vermilion, 4.3f, tailTip)

    // 2) ลำตัวและขาตามพฤติกรรม (ฐานแตะ y = 30f แม่นยำทั้งยืน นั่ง เดิน นอน)
    val bodyLift = -standW * 8f - walkW * 6f - leapW * 12f
    if (sleepW > 0.55f) {
        val sleepBody = Path().apply {
            moveTo(-31f, 26f); cubicTo(-31f, 2f - b * 3.8f, 18f, -2f - b * 4.2f, 31f, 20f); cubicTo(29f, 32f, -18f, 32f, -31f, 26f); close()
        }
        drawPath(sleepBody, CreaturePalette.SlateBlue)
        drawOval(CreaturePalette.IvoryCream, Offset(-10f, 12f), Size(29f, 15f))
        drawOval(CreaturePalette.IvoryCream, Offset(6f, 20f), Size(18f, 9f))
    } else {
        val torso = Path().apply {
            moveTo(-18f, 28f + bodyLift)
            cubicTo(-22f, 2f + bodyLift, -16f, -24f + bodyLift, -8f, -29f + bodyLift)
            lineTo(11f, -29f + bodyLift)
            cubicTo(22f, -14f + bodyLift, 22f, 4f + bodyLift, 18f, 28f + bodyLift)
            close()
        }
        clipPath(torso) {
            drawPath(torso, Brush.linearGradient(listOf(CreaturePalette.InkCharcoal, CreaturePalette.SlateBlue)))
            drawPath(
                Path().apply {
                    moveTo(-4f, -29f + bodyLift); cubicTo(-8f, -8f + bodyLift, -6f, 10f + bodyLift, 2f, 30f)
                    lineTo(18f, 30f); cubicTo(18f, 6f + bodyLift, 16f, -14f + bodyLift, 8f, -29f + bodyLift); close()
                },
                CreaturePalette.IvoryCream
            )
            drawFurTuft(Offset(0f, -14f + bodyLift), 112f, 9f, 3.3f, CreaturePalette.IvoryCream)
            drawFurTuft(Offset(8f, -12f + bodyLift), 68f, 8f, 3.1f, CreaturePalette.IvoryCream)
            drawDryBrushLines(rig, Offset(-12f, -16f + bodyLift), Offset(-10f, 18f + bodyLift), Offset(1f, 0f), CreaturePalette.DeepInk, 2, 4f, 0.9f)
        }
        drawGoldAccent(rig, torso, 0.7f, 0.35f)

        if (standW + walkW + leapW > 0.15f) {
            val legs = listOf(
                Triple(Offset(-12f, 14f + bodyLift), PI.toFloat(), CreaturePalette.SlateBlue),
                Triple(Offset(-5f, 16f + bodyLift), 0f, CreaturePalette.DeepInk),
                Triple(Offset(6f, 15f + bodyLift), 0f, CreaturePalette.IvoryCream),
                Triple(Offset(13f, 15f + bodyLift), PI.toFloat(), CreaturePalette.WarmCream)
            )
            legs.forEach { (hip, ph, col) ->
                val sx = sin(g + ph) * 8f * walkW
                val sy = max(0f, -cos(g + ph)) * 5f * walkW + leapW * 8f
                val ik = solveTwoBoneIK(hip, Offset(hip.x + sx, 30f - sy), 9.5f, 9.5f, bendDir = 1f)
                drawLine(col, hip, ik.mid, 5.2f, StrokeCap.Round)
                drawLine(col, ik.mid, ik.end, 4.4f, StrokeCap.Round)
            }
        } else {
            drawLine(CreaturePalette.MistGray.copy(alpha = 0.6f), Offset(6f, 2f), Offset(6f, 26f), 1.4f, StrokeCap.Round)
            if (playW > 0.18f) {
                val pawY = lerpF(22f, -34f, playW) + sin(t * 5.2f) * 3.5f * playW
                val pawX = lerpF(10f, 12f, playW)
                drawLine(CreaturePalette.IvoryCream, Offset(8f, -4f), Offset(pawX, pawY), 5.6f, StrokeCap.Round)
                drawCircle(CreaturePalette.WarmCream, 3.6f, Offset(pawX, pawY))
            }
        }
    }

    // 3) ปลอกคอริบบิ้นแดงชาด + กระดิ่ง suzu ทอง
    val neckPos = Offset(lerpF(1f, 16f, sleepW), lerpF(-29f + bodyLift, 12f, sleepW))
    if (sleepW < 0.55f) {
        drawLine(CreaturePalette.Vermilion, Offset(neckPos.x - 10f, neckPos.y), Offset(neckPos.x + 10f, neckPos.y + 1f), 4.0f, StrokeCap.Round)
        val bellX = neckPos.x + 2f + grooveX * 0.45f
        drawCircle(CreaturePalette.GoldLeaf, 3.4f, Offset(bellX, neckPos.y + 4.5f))
        drawCircle(CreaturePalette.DeepInk, 0.9f, Offset(bellX, neckPos.y + 5.2f))
    }

    // 4) หัวเพรียวคม + หูกระตุกอิสระ + หูฟัง Enso สีแดงชาด + คลื่นเสียง + โน้ตเพลง
    val headCenter = Offset(neckPos.x + grooveX, neckPos.y - lerpF(15f, -3f, sleepW) + beatBob)
    withTransform({ translate(headCenter.x, headCenter.y); rotate(lerpF(grooveTilt, 16f, sleepW), Offset.Zero) }) {
        drawResonanceRings(Offset(0f, 2f), callW, vocal, t, CreaturePalette.Vermilion, 46f)
        if (callW > 0.25f || vocal > 0.55f) {
            val nProg = (t * 0.72f) % 1f
            drawFloatingNoteGlyph(
                Offset(24f + sin(t * 2.5f) * 4f, -14f - nProg * 22f),
                CreaturePalette.Vermilion,
                (1f - nProg) * maxOf(callW, vocal * 0.65f) * 0.9f,
                0.92f
            )
        }
        val headPath = Path().apply {
            moveTo(-14f, 4f); lineTo(-17f, -19f); lineTo(-5f, -10f); lineTo(7f, -10f)
            lineTo(16f, -20f); lineTo(15f, 3f); cubicTo(10f, 12f, -8f, 12f, -14f, 4f); close()
        }
        drawPath(headPath, CreaturePalette.IvoryCream)
        withTransform({ rotate(-rig.earTwitchL * 13f, Offset(-12f, -8f)) }) {
            drawPath(Path().apply { moveTo(-17f, -19f); lineTo(-5f, -10f); lineTo(-1f, -2f); lineTo(-14f, -2f); close() }, CreaturePalette.InkCharcoal)
            drawPath(Path().apply { moveTo(-14f, -15f); lineTo(-8f, -10f); lineTo(-12f, -7f); close() }, CreaturePalette.Vermilion)
        }
        withTransform({ rotate(rig.earTwitchR * 11f, Offset(12f, -8f)) }) {
            drawPath(Path().apply { moveTo(16f, -20f); lineTo(7f, -10f); lineTo(4f, -2f); lineTo(15f, -2f); close() }, CreaturePalette.InkCharcoal)
            drawPath(Path().apply { moveTo(13f, -16f); lineTo(9f, -10f); lineTo(13f, -7f); close() }, CreaturePalette.Vermilion)
        }
        val happyClose = (if (idleW > 0.45f) 0.85f else 0f) + playW * 0.7f
        drawExpressiveEye(Offset(-6.5f, 0f), 3.3f, 2.2f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.SlateBlue, tiltDeg = 8f, happySmile = happyClose)
        drawExpressiveEye(Offset(6.5f, 0f), 3.3f, 2.2f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.SlateBlue, tiltDeg = -8f, happySmile = happyClose)
        drawCircle(CreaturePalette.Vermilion, 1.7f, Offset(0f, 4.2f))
        if (callW > 0.25f || vocal > 0.45f) {
            drawOval(CreaturePalette.CrimsonDark, Offset(-2.4f, 6.2f), Size(4.8f, 3.2f * (0.4f + callW + vocal * 0.4f)))
        } else if (playW > 0.52f) {
            drawOval(CreaturePalette.SoftVermilion, Offset(-2.2f, 6.5f), Size(4.4f, 2.5f))
        }
        val wFlex = sin(t * 2.8f) * 1.4f
        for (side in listOf(-1f, 1f)) {
            drawLine(CreaturePalette.MistGray, Offset(side * 10f, 4f), Offset(side * 25f, 2f + wFlex), 1.0f)
            drawLine(CreaturePalette.MistGray, Offset(side * 10f, 6f), Offset(side * 24f, 7f - wFlex * 0.5f), 1.0f)
        }
    }
}

// [09] ผีเสื้อ (Ageha Swallowtail) — มุมมอง Perspective, ลายเวนกิโมโน, ขาเล็กเกาะพัก, พับปีกนอนสนิท
private fun DrawScope.drawButterflyV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val high = rig.smoothHigh
    val flyW = (rig.flyW + rig.idleW * 0.5f).coerceIn(0f, 1f)
    val sitW = rig.sitW
    val sleepW = rig.sleepW
    val playW = rig.playW
    val callW = rig.callW

    drawOrganicInkFlecks(rig, 54f, count = 6, seed = 9.1f)

    val flapFreq = lerpF(1.6f, 7.6f + high * 3.0f, flyW)
    val open = lerpF(0.28f, 0.96f, sin(t * flapFreq) * 0.5f + 0.5f) * flyW +
        lerpF(0.45f, 0.88f, sin(t * 1.4f) * 0.5f + 0.5f) * sitW +
        lerpF(0.60f, 1.00f, sin(t * 2.5f) * 0.5f + 0.5f) * playW +
        0.10f * sleepW
    val bob = sin(t * flapFreq) * 6f * flyW + rig.breath * 1.5f

    withTransform({ translate(0f, bob); rotate(lerpF(-14f, 0f, sitW + sleepW), Offset.Zero) }) {
        drawResonanceRings(Offset.Zero, callW, rig.smoothVocal, t, CreaturePalette.SoftVermilion, 40f)
        if (sitW + sleepW > 0.25f) {
            for (side in listOf(-1f, 1f)) {
                drawLine(CreaturePalette.DeepInk, Offset(side * 2f, 4f), Offset(side * 9f, 16f), 1.1f, StrokeCap.Round)
                drawLine(CreaturePalette.DeepInk, Offset(side * 2f, 12f), Offset(side * 8f, 22f), 1.1f, StrokeCap.Round)
            }
        }
        for ((side, bias) in listOf(Pair(-1f, 0.84f), Pair(1f, 1f))) {
            withTransform({ scale(scaleX = side * open.coerceAtLeast(0.08f) * bias, scaleY = 1f, pivot = Offset.Zero) }) {
                val fore = Path().apply { moveTo(0f, -2f); cubicTo(14f, -44f, 44f, -52f, 56f, -30f); cubicTo(54f, -12f, 26f, 0f, 0f, 0f); close() }
                clipPath(fore) {
                    drawPath(fore, CreaturePalette.DeepInk)
                    drawPath(Path().apply { moveTo(4f, -3f); cubicTo(16f, -34f, 38f, -40f, 48f, -24f); cubicTo(42f, -12f, 22f, -3f, 4f, -3f); close() }, Brush.linearGradient(listOf(CreaturePalette.SlateBlue, CreaturePalette.LightMist)))
                    drawOval(CreaturePalette.Vermilion, Offset(14f, -28f), Size(20f, 14f))
                    for (v in 0..4) drawLine(CreaturePalette.DeepInk.copy(alpha = 0.72f), Offset(0f, -2f), Offset(18f + v * 9f, -38f + v * 7f), 1.1f)
                    listOf(Offset(48f, -30f), Offset(50f, -21f), Offset(44f, -13f)).forEach { drawCircle(CreaturePalette.IvoryCream, 2.2f, it) }
                }
                drawGoldAccent(rig, fore, 0.75f, 0.55f)
                val hind = Path().apply {
                    moveTo(0f, 2f); cubicTo(22f, 0f, 48f, 12f, 42f, 34f); lineTo(44f, 44f); lineTo(36f, 36f); cubicTo(22f, 44f, 2f, 28f, 0f, 2f); close()
                }
                clipPath(hind) {
                    drawPath(hind, CreaturePalette.SlateBlue)
                    drawPath(Path().apply { moveTo(3f, 4f); cubicTo(18f, 6f, 36f, 14f, 32f, 28f); cubicTo(18f, 34f, 4f, 24f, 3f, 4f); close() }, CreaturePalette.PaleWash.copy(alpha = 0.72f))
                    drawOval(CreaturePalette.Vermilion, Offset(14f, 14f), Size(14f, 10f))
                    for (v in 0..3) drawLine(CreaturePalette.DeepInk.copy(alpha = 0.65f), Offset(0f, 3f), Offset(32f - v * 6f, 16f + v * 7f), 1.0f)
                    drawCircle(CreaturePalette.IvoryCream, 2.1f, Offset(36f, 28f))
                }
                drawGoldAccent(rig, hind, 0.75f, 0.55f)
            }
        }
        drawLine(CreaturePalette.DeepInk, Offset(0f, -12f), Offset(0f, 22f), 5.2f, StrokeCap.Round)
        for (s in -1..2) drawLine(CreaturePalette.MistGray.copy(alpha = 0.5f), Offset(-2.5f, s * 6f), Offset(2.5f, s * 6f), 0.9f)
        // งวงม้วนเล็กจิ๋ว
        drawArc(CreaturePalette.DeepInk, 30f, 240f, false, Offset(-2.5f, -16f), Size(5f, 5f), style = Stroke(0.9f))
        val antSway = sin(t * 4f) * (2f + high * 4f) * (1f - sleepW * 0.7f)
        for (side in listOf(-1f, 1f)) {
            drawPath(Path().apply { moveTo(0f, -12f); cubicTo(side * 6f, -24f, side * (12f + antSway), -32f, side * (15f + antSway), -34f) }, CreaturePalette.DeepInk, style = Stroke(1.3f, cap = StrokeCap.Round))
            drawCircle(CreaturePalette.Vermilion, 1.9f, Offset(side * (15f + antSway), -34f))
        }
    }
}

// [10] นกฮูก (Fukurō) — จานหน้ารูปหัวใจ, ขนหูตั้งตามอารมณ์, หัวเอียงมอง ±22°, ปีกเงียบ 3 ชั้น
private fun DrawScope.drawOwlV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val b = rig.breath
    val flyW = rig.flyW
    val sitW = rig.sitW + rig.idleW * 0.5f
    val sleepW = rig.sleepW
    val standW = rig.standW
    val playW = rig.playW
    val callW = rig.callW

    drawOrganicInkFlecks(rig, 62f, count = 6, seed = 10.5f)

    val flap = sin(t * 3.1f) * 14f * flyW
    val puff = 1f + sitW * 0.14f + sleepW * 0.12f + callW * 0.16f + b * 0.048f + rig.shiverAmount * 0.06f

    for (side in listOf(-1f, 1f)) {
        withTransform({
            translate(side * 12f * puff, -8f)
            rotate(lerpF(82f * side, (-22f - flap) * side, flyW), Offset.Zero)
        }) {
            if (flyW > 0.15f) {
                for (i in 0..6) {
                    drawFeatherBlade(
                        Offset.Zero, side * (-10f + i * 11f), lerpF(32f, 58f - i * 4.5f, flyW), 11f,
                        if (i % 2 == 0) CreaturePalette.IvoryCream else CreaturePalette.WarmCream,
                        if (i < 2) CreaturePalette.Vermilion else CreaturePalette.InkCharcoal,
                        curve = -3f * side, rig = rig
                    )
                }
            } else {
                val folded = Path().apply { moveTo(0f, -4f); cubicTo(side * 16f, 2f, side * 14f, 34f, side * 2f, 44f); cubicTo(side * -4f, 28f, side * -4f, 8f, 0f, -4f); close() }
                drawPath(folded, CreaturePalette.MistGray)
                for (r in 0..2) drawScaleArc(Offset(side * 6f, 10f + r * 9f), 5f, 90f, CreaturePalette.InkCharcoal.copy(alpha = 0.45f))
                drawGoldAccent(rig, folded, 0.7f, 0.35f)
            }
        }
    }

    drawOval(CreaturePalette.MistGray, Offset(-14f, 20f), Size(28f, 16f))
    if (flyW < 0.5f) {
        for (tx in listOf(-8f, 8f)) {
            drawLine(CreaturePalette.AmberIris, Offset(tx, 26f), Offset(tx, 34f), 3.0f, StrokeCap.Round)
            drawLine(CreaturePalette.InkCharcoal, Offset(tx - 4f, 34f), Offset(tx + 4f, 34f), 2.2f, StrokeCap.Round)
        }
    }

    val bw = 20f * puff
    val bh = 26f * lerpF(1f, 0.90f, sleepW)
    val torso = Path().apply {
        moveTo(0f, -bh); cubicTo(bw * 1.15f, -bh * 0.4f, bw * 1.1f, bh * 0.7f, 0f, bh)
        cubicTo(-bw * 1.1f, bh * 0.7f, -bw * 1.15f, -bh * 0.4f, 0f, -bh); close()
    }
    clipPath(torso) {
        drawPath(torso, Brush.verticalGradient(listOf(CreaturePalette.IvoryCream, CreaturePalette.WarmCream, CreaturePalette.LightMist)))
        for (row in 0..3) {
            for (col in -2..2) {
                if ((row + col) % 2 == 0) drawScaleArc(Offset(col * 6.5f, -6f + row * 7.5f), 4.2f, 90f, CreaturePalette.MistGray.copy(alpha = 0.72f), 1.1f)
            }
        }
    }

    // chest: layered chevron feathers + soft belly highlight (reads as volume, not a flat card)
    clipPath(torso) {
        drawOval(CreaturePalette.PaleWash.copy(alpha = 0.55f), Offset(-bw * 0.55f, -bh * 0.1f), Size(bw * 1.1f, bh * 1.2f))
        for (row in 0..4) {
            val yy = -2f + row * 6.2f
            val w = 11f - row * 0.9f
            drawPath(Path().apply { moveTo(-w, yy - 2.4f); quadraticBezierTo(0f, yy + 4.2f, w, yy - 2.4f) }, CreaturePalette.InkCharcoal.copy(alpha = 0.30f), style = Stroke(1.1f, cap = StrokeCap.Round))
        }
    }
    if (sitW > 0.3f && flyW < 0.4f) {
        // perch branch under the talons
        drawLine(Color(0xFF5B4636), Offset(-34f, 36f), Offset(34f, 34f), 4.2f, StrokeCap.Round)
        drawLine(Color(0xFF8A6F55).copy(alpha = 0.6f), Offset(-30f, 34.6f), Offset(30f, 32.8f), 1.2f, StrokeCap.Round)
    }

    val headY = lerpF(-20f, -13f, sleepW) - standW * 3f
    val headTilt = rig.lookX * (14f * standW + 6f * sitW) + sin(t * 4.2f) * 14f * playW
    // 3D head turn: the face slides across the skull and the far side foreshortens
    val yaw = (rig.lookX * (0.55f + 0.25f * standW)).coerceIn(-0.8f, 0.8f)
    val fx = yaw * 5.5f
    withTransform({ translate(0f, headY); rotate(headTilt, Offset.Zero) }) {
        drawResonanceRings(Offset(0f, 6f), callW, rig.smoothVocal, t, CreaturePalette.AmberIris, 38f)
        val tuftLift = lerpF(6f, 14f, standW) - sleepW * 5f + callW * 4f
        val head = Path().apply {
            moveTo(-17f, -3f)
            lineTo(-15f + fx * 0.3f, -15f - tuftLift * 0.9f)
            quadraticBezierTo(-9f, -14f, -6f, -12.5f)
            quadraticBezierTo(0f, -15f, 6f, -12.5f)
            quadraticBezierTo(9f, -14f, 15f + fx * 0.3f, -15f - tuftLift * 0.9f)
            lineTo(17f, -3f)
            cubicTo(19f, 7f, 10f, 14f, 0f, 14.5f)
            cubicTo(-10f, 14f, -19f, 7f, -17f, -3f); close()
        }
        drawPath(head, Brush.radialGradient(listOf(CreaturePalette.IvoryCream, CreaturePalette.WarmCream, CreaturePalette.MistGray), center = Offset(-4f + fx, -6f), radius = 26f))
        drawPath(head, CreaturePalette.InkCharcoal.copy(alpha = 0.28f), style = Stroke(1.0f, join = StrokeJoin.Round))
        for (sd in listOf(-1f, 1f)) {
            // ear-tuft feather stripes in vermilion
            drawLine(CreaturePalette.Vermilion, Offset(sd * 13f + fx * 0.3f, -13f - tuftLift * 0.7f), Offset(sd * 10f, -5f), 1.6f, StrokeCap.Round)
            drawLine(CreaturePalette.InkCharcoal.copy(alpha = 0.6f), Offset(sd * 11f + fx * 0.3f, -12f - tuftLift * 0.5f), Offset(sd * 8.5f, -6f), 1.1f, StrokeCap.Round)
        }
        // twin facial discs with concentric feather rings
        for (sd in listOf(-1f, 1f)) {
            val near = 1f + yaw * sd * 0.14f          // the side facing us is bigger
            val cx = sd * 7.4f * (1f - yaw * sd * 0.10f) + fx
            val dr = 10.6f * near
            drawCircle(CreaturePalette.IvoryCream, dr, Offset(cx, 0.5f))
            drawCircle(CreaturePalette.MistGray.copy(alpha = 0.70f), dr, Offset(cx, 0.5f), style = Stroke(1.1f))
            drawCircle(CreaturePalette.MistGray.copy(alpha = 0.40f), dr * 0.74f, Offset(cx, 0.5f), style = Stroke(0.8f))
            for (k in 0 until 14) {
                val a = k * (2f * PI.toFloat() / 14f)
                drawLine(CreaturePalette.MistGray.copy(alpha = 0.5f), Offset(cx + cos(a) * dr * 0.78f, 0.5f + sin(a) * dr * 0.78f), Offset(cx + cos(a) * dr * 0.98f, 0.5f + sin(a) * dr * 0.98f), 0.8f, StrokeCap.Round)
            }
        }
        // stern brow feathers (relax when sleeping)
        val browUp = 1f - sleepW * 0.7f
        for (sd in listOf(-1f, 1f)) {
            drawPath(Path().apply {
                moveTo(fx * 0.6f, -5f); lineTo(sd * 15f + fx, -10.5f * browUp - 1f); lineTo(sd * 12f + fx, -4.5f); lineTo(fx * 0.6f, -1f); close()
            }, CreaturePalette.InkCharcoal.copy(alpha = 0.70f))
        }
        // big amber eyes with dark rims
        for (sd in listOf(-1f, 1f)) {
            val near = 1f + yaw * sd * 0.14f
            val ex = sd * 7.4f * (1f - yaw * sd * 0.10f) + fx
            drawCircle(CreaturePalette.InkCharcoal.copy(alpha = 0.85f), 6.7f * near, Offset(ex, 1f))
            drawExpressiveEye(Offset(ex, 1f), 5.5f * near, 5.2f * near, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.AmberIris)
        }
        // small hooked beak
        val bd = callW * 3.2f
        val bx = fx * 1.25f
        drawPath(Path().apply {
            moveTo(bx, -1.8f); cubicTo(bx + 3.4f, 0.8f, bx + 2.8f, 5.4f + bd, bx, 8.6f + bd)
            cubicTo(bx - 2.8f, 5.4f + bd, bx - 3.4f, 0.8f, bx, -1.8f); close()
        }, Brush.verticalGradient(listOf(CreaturePalette.SoftVermilion, CreaturePalette.Vermilion), startY = -2f, endY = 9f))
        drawLine(CreaturePalette.InkCharcoal.copy(alpha = 0.6f), Offset(bx, 1.5f), Offset(bx, 6.5f + bd), 0.8f, StrokeCap.Round)
    }
}

// [11] เต่าทะเล — กระดองลาย Kikko เต็มแผ่น + ขอบหยักนูน, ลายเกล็ดหัว/ครีบ, พายเลข 8
private fun DrawScope.drawSeaTurtleV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val b = rig.breath
    val swimW = rig.swimW
    val sleepW = rig.sleepW
    val standW = rig.standW
    val walkW = rig.walkW
    val playW = rig.playW
    val callW = rig.callW

    drawOrganicInkFlecks(rig, 64f, count = 6, seed = 11.2f)

    val bob = sin(t * 1.8f) * (3.5f + swimW * 3.5f)
    val paddleRot = sin(t * 2.4f) * (34f * swimW + 18f * walkW) + sin(t * 1.3f) * 8f * rig.idleW - 48f * sleepW + 16f * standW
    val paddleLift = cos(t * 2.4f) * 6.5f * swimW

    for (i in 0..(if (playW > 0.3f || callW > 0.3f) 3 else 1)) {
        val cycle = (t * 0.36f + i * 0.31f) % 1f
        drawMicroDroplet(Offset(54f + sin(t * 2f + i) * 3f, -12f - cycle * 34f), 1.4f + cycle * 2.4f, alpha = (1f - cycle) * 0.72f)
    }

    withTransform({ translate(0f, bob) }) {
        drawResonanceRings(Offset(42f, -10f), callW, rig.smoothVocal, t, CreaturePalette.JadeMist, 38f)
        val rearFlipper = Path().apply { moveTo(-36f, 6f); cubicTo(-48f, 10f, -52f, 20f, -42f, 22f); cubicTo(-32f, 22f, -26f, 14f, -30f, 8f); close() }
        clipPath(rearFlipper) {
            drawPath(rearFlipper, CreaturePalette.DeepNavy)
            for (k in 0..3) drawCircle(CreaturePalette.LightMist.copy(alpha = 0.25f), 2.8f, Offset(-42f + k * 4f, 14f + (k % 2) * 3f))
        }
        val neckStretch = standW * 8f - sleepW * 6f
        withTransform({ translate(32f + neckStretch, lerpF(-12f, -4f, sleepW)); rotate(lerpF(rig.lookY * 6f, 14f, sleepW), Offset.Zero) }) {
            val head = Path().apply { moveTo(-8f, -4f); cubicTo(4f, -12f, 20f, -10f, 22f, 0f); cubicTo(20f, 9f, 4f, 9f, -8f, 6f); close() }
            clipPath(head) {
                drawPath(head, CreaturePalette.SlateTeal)
                listOf(Offset(2f, -3f), Offset(9f, -5f), Offset(6f, 2f), Offset(14f, -1f)).forEach {
                    drawCircle(CreaturePalette.DeepNavy.copy(alpha = 0.45f), 3.0f, it)
                    drawCircle(CreaturePalette.LightMist.copy(alpha = 0.35f), 3.0f, it, style = Stroke(0.7f))
                }
            }
            drawExpressiveEye(Offset(14f, -2f), 2.5f, 2.1f, rig.blinkAmount, sleepW, rig.lookX, rig.lookY, rig.pupilScale, irisColor = CreaturePalette.InkCharcoal)
        }
        val shell = Path().apply {
            moveTo(-38f, 4f); cubicTo(-34f, -30f - b * 2f, 26f, -34f - b * 2f, 36f, -2f); cubicTo(18f, 14f, -18f, 14f, -38f, 4f); close()
        }
        clipPath(shell) {
            drawPath(shell, Brush.verticalGradient(listOf(CreaturePalette.JadeMist, CreaturePalette.SlateTeal, CreaturePalette.DeepNavy)))
            val hexCenters = listOf(Offset(-18f, -10f), Offset(0f, -16f), Offset(18f, -10f), Offset(-10f, 2f), Offset(10f, 2f))
            hexCenters.forEach { c ->
                val hex = Path().apply {
                    for (i in 0..5) {
                        val a = (i * 60f) * PI.toFloat() / 180f
                        val hx = c.x + cos(a) * 11.4f
                        val hy = c.y + sin(a) * 8.8f
                        if (i == 0) moveTo(hx, hy) else lineTo(hx, hy)
                    }
                    close()
                }
                drawPath(hex, CreaturePalette.DeepNavy.copy(alpha = 0.38f))
                drawPath(hex, if (rig.surfaceStyle == CreatureSurfaceStyle.MAKI_E_GOLD) CreaturePalette.GoldLeaf.copy(alpha = 0.85f) else CreaturePalette.LightMist.copy(alpha = 0.78f), style = Stroke(1.3f))
                drawCircle(CreaturePalette.Vermilion, 1.9f, c)
            }
            // รอยต่อแผ่นขอบกระดอง (Marginal Scutes)
            for (m in -3..3) {
                val mx = m * 9.5f
                drawLine(CreaturePalette.IvoryCream.copy(alpha = 0.36f), Offset(mx, 2f), Offset(mx * 1.05f, 11f), 0.9f)
            }
            drawArc(CreaturePalette.PaleWash.copy(alpha = 0.5f), 20f, 140f, false, Offset(-36f, -12f), Size(72f, 26f), style = Stroke(2.2f))
        }
        drawPath(shell, CreaturePalette.DeepInk.copy(alpha = 0.45f), style = Stroke(1.1f))
        withTransform({ translate(16f, 6f + paddleLift); rotate(24f + paddleRot, Offset.Zero) }) {
            val flipper = Path().apply { moveTo(-8f, -4f); cubicTo(14f, -10f, 34f, -2f, 30f, 10f); cubicTo(18f, 16f, -2f, 10f, -8f, -4f); close() }
            clipPath(flipper) {
                drawPath(flipper, CreaturePalette.SlateBlue)
                for (r in 0..1) for (c in 0..4) {
                    drawCircle(CreaturePalette.DeepNavy.copy(alpha = 0.55f), 2.8f, Offset(-2f + c * 6.5f, r * 6f))
                    drawCircle(CreaturePalette.LightMist.copy(alpha = 0.3f), 2.8f, Offset(-2f + c * 6.5f, r * 6f), style = Stroke(0.6f))
                }
            }
            drawGoldAccent(rig, flipper, 0.75f, 0.45f)
        }
    }
}

// [12] โคมลอยญี่ปุ่น 5 ดวง — ซี่ไม้ไผ่, ลาย Seigaiha, เปลวเทียนซ้อน 2 ชั้น, ห่วงแขวน, พู่หน่วงจังหวะ, ประกายไฟ
private fun DrawScope.drawSkyLanternsV2(rig: CreatureRigState) {
    val t = rig.movePhase
    val bass = rig.smoothBass
    val high = rig.smoothHigh
    val sleepW = rig.sleepW
    val flyW = rig.flyW
    val leapW = rig.leapW
    val playW = rig.playW
    val callW = rig.callW

    data class LanternSpec(val base: Offset, val scale: Float, val phase: Float, val hero: Boolean)
    val cluster = listOf(
        LanternSpec(Offset(-26f, -48f), 0.46f, 0.7f, false),
        LanternSpec(Offset(26f, -42f), 0.54f, 1.8f, false),
        LanternSpec(Offset(-36f, 8f), 0.72f, 2.5f, false),
        LanternSpec(Offset(34f, 14f), 0.78f, 3.6f, false),
        LanternSpec(Offset(0f, -6f), 1.08f, 0.0f, true)
    )

    if (sleepW < 0.7f) {
        for (i in 0..6) {
            val cycle = (t * 0.44f + i * 0.145f) % 1f
            val sx = (i - 3f) * 12f + sin(t * 2.2f + i) * 6f
            val sy = 22f - cycle * 92f
            drawCircle(
                CreaturePalette.GoldGlow.copy(alpha = (1f - cycle) * (0.4f + leapW * 0.35f + callW * 0.35f + high * 0.25f)),
                1.3f + (if (i % 2 == 0) 0.7f else 0f),
                Offset(sx, sy)
            )
        }
    }

    cluster.forEach { spec ->
        val swirl = if (playW > 0.2f) Offset(cos(t * 1.4f + spec.phase) * 8f * playW, sin(t * 1.4f + spec.phase) * 5f * playW) else Offset.Zero
        val floatY = sin(t * 1.45f + spec.phase) * 5.5f - (flyW * 12f * spec.scale) - leapW * 10f
        val swayDeg = sin(t * 1.1f + spec.phase) * (4.5f + flyW * 4.5f)
        val glowAlpha = lerpF(0.45f + bass * 0.25f + callW * 0.32f + leapW * 0.25f, 0.14f, sleepW)
        val flicker = 1f + sin(t * 9.5f + spec.phase * 3f) * (0.06f + high * 0.10f)

        withTransform({
            translate(spec.base.x + swirl.x + flyW * sin(spec.phase) * 6f, spec.base.y + floatY + swirl.y)
            rotate(swayDeg, Offset.Zero)
            scale(spec.scale, spec.scale, Offset.Zero)
        }) {
            drawSoftGlow(Offset(0f, 4f), (32f + callW * 16f + leapW * 12f) * flicker, CreaturePalette.GoldGlow, glowAlpha)
            // ห่วงลวดด้านบน
            drawArc(CreaturePalette.InkCharcoal.copy(alpha = 0.65f), 180f, 180f, false, Offset(-5f, -24f), Size(10f, 10f), style = Stroke(1.2f))
            val body = Path().apply {
                moveTo(-12f, -18f); cubicTo(-20f, -6f, -18f, 12f, -9f, 20f); lineTo(9f, 20f); cubicTo(18f, 12f, 20f, -6f, 12f, -18f); close()
            }
            clipPath(body) {
                drawPath(body, Brush.verticalGradient(listOf(if (sleepW > 0.5f) CreaturePalette.CrimsonDark else CreaturePalette.Vermilion, CreaturePalette.SoftVermilion, CreaturePalette.GoldGlow, CreaturePalette.LanternCore)))
                for (rx in listOf(-6f, 0f, 6f)) {
                    drawPath(Path().apply { moveTo(rx * 0.9f, -18f); cubicTo(rx * 1.4f, -2f, rx * 1.3f, 12f, rx * 0.7f, 20f) }, CreaturePalette.InkCharcoal.copy(alpha = 0.25f), style = Stroke(0.8f))
                }
                for (ry in listOf(-8f, 2f, 12f)) drawLine(CreaturePalette.WarmCream.copy(alpha = 0.25f), Offset(-18f, ry), Offset(18f, ry), 0.7f)
                if (spec.hero) {
                    drawArc(CreaturePalette.CrimsonDark.copy(alpha = 0.28f), 195f, 150f, false, Offset(-12f, -5f), Size(16f, 12f), style = Stroke(1.0f))
                    drawArc(CreaturePalette.CrimsonDark.copy(alpha = 0.28f), 195f, 150f, false, Offset(-4f, -5f), Size(16f, 12f), style = Stroke(1.0f))
                } else {
                    drawCircle(CreaturePalette.CrimsonDark.copy(alpha = 0.22f), 4.5f, Offset(0f, -2f), style = Stroke(0.9f))
                }
            }
            drawGoldAccent(rig, body, 0.85f, 0.55f)
            drawLine(CreaturePalette.DeepInk, Offset(-12f, -18f), Offset(12f, -18f), 2.4f, StrokeCap.Round)
            drawLine(CreaturePalette.DeepInk, Offset(-9f, 20f), Offset(9f, 20f), 2.4f, StrokeCap.Round)

            val flameH = (11f + bass * 4.2f + callW * 3.5f) * flicker * lerpF(1f, 0.52f, sleepW)
            drawOval(CreaturePalette.GoldGlow, Offset(-4.5f, 18f - flameH), Size(9f, flameH))
            drawOval(CreaturePalette.PearlCore, Offset(-2.3f, 18f - flameH * 0.7f), Size(4.6f, flameH * 0.7f))

            val tSwing = sin(t * 1.1f + spec.phase - 0.8f) * 4.8f
            drawLine(CreaturePalette.Vermilion, Offset(0f, 20f), Offset(tSwing, 34f), 1.6f, StrokeCap.Round)
            drawLine(CreaturePalette.CrimsonDark, Offset(tSwing, 28f), Offset(tSwing + 2.0f, 36f), 0.9f, StrokeCap.Round)
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// 7. Composable Wrapper สำหรับแปะลงในหน้าจอแอปของคุณได้ทันที
// ──────────────────────────────────────────────────────────────────────────────
@Composable
fun JapaneseCreatureLayer(
    type: CreatureType,
    posture: CreaturePosture = type.defaultPosture,
    audio: CreatureAudioInput = CreatureAudioInput(),
    surfaceStyle: CreatureSurfaceStyle = CreatureSurfaceStyle.SUMI_E_INK,
    anchorPosition: Offset? = null, // null = กึ่งกลาง Canvas
    scaleOverride: Float? = null,
    waveSlopeDeg: Float = 0f,
    alignToGround: Boolean = true,
    showDebugAnchor: Boolean = false,
    modifier: Modifier = Modifier
) {
    val rig = remember { CreatureRigState(type, surfaceStyle) }
    val latestPosture by rememberUpdatedState(posture)
    val latestAudio by rememberUpdatedState(audio)
    val latestStyle by rememberUpdatedState(surfaceStyle)
    var frameTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(type) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = (nanos - lastNanos) / 1_000_000_000f
                    rig.step(dt, latestPosture, latestAudio, type, latestStyle)
                    frameTick++
                }
                lastNanos = nanos
            }
        }
    }

    Canvas(modifier = modifier) {
        if (frameTick >= 0) {
            val baseScale = scaleOverride ?: (minOf(size.width, size.height) / 185f)
            val rawAnchor = anchorPosition ?: Offset(size.width * 0.5f, size.height * 0.5f)
            val yShift = if (alignToGround) {
                (rig.currentType.tuning.groundOffsetY + rig.currentType.tuning.defaultAirLift) * baseScale * rig.currentType.tuning.scaleMultiplier
            } else 0f
            drawJapaneseCreature(
                rig = rig,
                center = Offset(rawAnchor.x, rawAnchor.y - yShift),
                scale = baseScale,
                rotationDeg = waveSlopeDeg * rig.currentType.tuning.slopeFollow,
                showDebugAnchor = showDebugAnchor
            )
        }
    }
}
