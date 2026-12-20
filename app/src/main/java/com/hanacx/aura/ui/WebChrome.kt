package com.hanacx.aura.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.AuraTab
import com.hanacx.aura.model.AuraThemeTokens
import com.hanacx.aura.model.ExploreSubTab
import com.hanacx.aura.ui.theme.AuraGlassCard
import com.hanacx.aura.ui.theme.LiveSignalMeterBar

private val RedFault = Color(0xFFE5484D)
private val AmberBypass = Color(0xFFF59E0B)

/** Header that mirrors the web shell: HX tile, title + page subtitle, AUDIO pill, radio, DSP pill. */
@Composable
fun AuraTopBar(
    tokens: AuraThemeTokens,
    panelAlpha: Float,
    subtitle: String,
    audioOn: Boolean,
    bypass: Boolean,
    faultBypass: Boolean,
    onToggleAudio: () -> Unit,
    onToggleBypass: () -> Unit,
    onOpenRadio: () -> Unit
) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().statusBarsPadding()
            .background(tokens.surface.copy(alpha = ((panelAlpha + 0.08f).coerceAtMost(0.96f) * AuraLook.barOpacity / 100f)))
            .drawBehind {
                drawLine(tokens.hairline, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1f)
            }
    ) {
        val wide = maxWidth >= 420.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))
                    .background(tokens.elevated)
                    .border(1.dp, if (faultBypass) RedFault else tokens.strong, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                val brand = AuraImages.get(AuraImageKind.BRAND)
                if (brand != null) androidx.compose.foundation.Image(brand, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else Text("HX", color = tokens.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1)
            }

            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "AURA OS // HANAC-X", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (wide && !audioOn) {
                        Text(
                            "STANDBY", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(tokens.elevated)
                                .border(1.dp, tokens.strong, RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    if (faultBypass) "FAULT BYPASS" else subtitle,
                    color = if (faultBypass) RedFault else tokens.textSecondary,
                    fontFamily = FontFamily.Monospace, fontSize = 10.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }

            // AUDIO pill (icon only on phones, with label on wide screens)
            Row(
                Modifier.height(34.dp).clip(RoundedCornerShape(10.dp)).background(tokens.elevated)
                    .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
                    .clickable { onToggleAudio() }
                    .padding(horizontal = if (wide) 10.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(if (audioOn) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, null, tint = tokens.textPrimary, modifier = Modifier.size(17.dp))
                if (wide) Text(
                    if (audioOn) "AUDIO ON" else "AUDIO OFF", color = tokens.textPrimary,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
                )
            }
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tokens.elevated)
                    .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp)).clickable { onOpenRadio() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Radio, null, tint = tokens.textPrimary, modifier = Modifier.size(17.dp)) }
            Box(
                Modifier.height(34.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (bypass) AmberBypass else tokens.accent)
                    .clickable { onToggleBypass() }.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (bypass) "BYPASS" else "DSP ON",
                    color = if (bypass) Color.Black else tokens.accentFg,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
                )
            }
        }
    }
}

/** Floating pill nav with outlined icons and a filled selected indicator, like the web shell. */
@Composable
fun AuraBottomNav(current: AuraTab, tokens: AuraThemeTokens, alpha: Float, onSelect: (AuraTab) -> Unit) {
    val icons = listOf(Icons.Outlined.Home, Icons.Outlined.GridView, Icons.Outlined.Tune, Icons.Outlined.Settings)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(tokens.elevated.copy(alpha = ((alpha + 0.06f).coerceAtMost(0.95f) * AuraLook.barOpacity / 100f)))
            .border(1.dp, tokens.strong, RoundedCornerShape(24.dp))
            .padding(5.dp)
    ) {
        SlidingPillRow(AuraTab.entries.size, AuraTab.entries.indexOf(current), tokens, Modifier.fillMaxWidth(), 4.dp, 19.dp) { i, sel ->
            val tab = AuraTab.entries[i]
            val fg by animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, tween(220), label = "navFg")
            val iconScale by animateFloatAsState(if (sel) 1.16f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "navIcon")
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).bounceClick { onSelect(tab) }.padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icons[i], null, tint = fg, modifier = Modifier.size(20.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale })
                Spacer(Modifier.height(3.dp))
                Text(
                    tab.label, color = fg, fontSize = 11.sp, maxLines = 1, softWrap = false,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

/** Click with a springy press-in (scale 0.95) and release overshoot: the tactile feel of the web's .aura-ctrl buttons. */
fun Modifier.bounceClick(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.5f, stiffness = 650f), label = "bounce")
    this.graphicsLayer { scaleX = sc; scaleY = sc }.clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
}

/**
 * Equal-width items with ONE accent pill that glides (spring with a little overshoot, like the web's #hx-nav-pill)
 * to the selected item instead of each item fading its own background. The pill is drawn behind the items and its
 * position is read in the draw phase only, so the glide never recomposes anything.
 */
@Composable
fun SlidingPillRow(
    count: Int, selected: Int, tokens: AuraThemeTokens, modifier: Modifier = Modifier,
    gap: Dp = 4.dp, corner: Dp = 19.dp, item: @Composable (index: Int, selected: Boolean) -> Unit
) {
    val pos by animateFloatAsState(selected.toFloat(), spring(dampingRatio = 0.62f, stiffness = 380f), label = "pillPos")
    Row(
        modifier.drawBehind {
            val g = gap.toPx()
            val w = (size.width - g * (count - 1)) / count
            val x = pos * (w + g)
            val r = CornerRadius(corner.toPx())
            for (i in 3 downTo 1) {   // soft glow under the pill
                val e = i * 3.dp.toPx()
                drawRoundRect(tokens.accent.copy(alpha = 0.07f), Offset(x - e, -e * 0.2f + 2.dp.toPx()), Size(w + e * 2, size.height + e * 0.8f), CornerRadius(corner.toPx() + e))
            }
            drawRoundRect(
                Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(tokens.accent, Color.White, 0.22f), tokens.accent)),
                Offset(x, 0f), Size(w, size.height), r
            )
            drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(x + 1.dp.toPx(), 1.dp.toPx()), Size(w - 2.dp.toPx(), size.height - 2.dp.toPx()), r, style = Stroke(1.dp.toPx()))
        },
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        for (i in 0 until count) Box(Modifier.weight(1f)) { item(i, i == selected) }
    }
}

/** Three equal tabs with icons: library / radio / capture. */
@Composable
fun ExploreSegmentedBar(current: ExploreSubTab, tokens: AuraThemeTokens, alpha: Float, onSelect: (ExploreSubTab) -> Unit) {
    val icons = listOf(Icons.Rounded.MusicNote, Icons.Rounded.Radio, Icons.Rounded.Headphones)
    Box(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp))
            .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(16.dp)).padding(4.dp)
    ) {
        SlidingPillRow(ExploreSubTab.entries.size, ExploreSubTab.entries.indexOf(current), tokens, Modifier.fillMaxWidth().height(42.dp), 4.dp, 12.dp) { i, sel ->
            val tab = ExploreSubTab.entries[i]
            val fg by animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, tween(200), label = "segFg")
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).bounceClick { onSelect(tab) }.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
            ) {
                Icon(icons[i], null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(tab.label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
            }
        }
    }
}

/** Web-style Home: hero card, one big action, 2x2 tiles, dashed "games" placeholder. */
@Composable
fun HomeScreen(
    tokens: AuraThemeTokens,
    alpha: Float,
    title: String?,
    subtitle: String?,
    hasSource: Boolean,
    isPlaying: Boolean,
    captureActive: Boolean,
    levelDb: Float,
    onOpenTab: (AuraTab, ExploreSubTab?) -> Unit,
    onTogglePlay: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = isPlaying, paddingValues = PaddingValues(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(88.dp).clip(RoundedCornerShape(22.dp)).background(tokens.elevated)
                            .border(1.dp, tokens.hairline, RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Album, null, tint = if (isPlaying) tokens.accent else tokens.textMuted, modifier = Modifier.size(46.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (hasSource || captureActive) "กำลังใช้งาน" else "เริ่มต้นใช้งาน", color = tokens.textMuted, fontSize = 12.sp, maxLines = 1)
                        Text(
                            when {
                                captureActive -> "กำลังจับเสียงแอป"
                                else -> title ?: "ยังไม่ได้เล่นอะไร"
                            },
                            color = tokens.textPrimary, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            subtitle ?: "เลือกเพลงจากคลัง หรือฟังวิทยุออนไลน์",
                            color = tokens.textSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isPlaying || captureActive) LiveSignalMeterBar(levelDb = levelDb, tokens = tokens, label = "MASTER OUTPUT RMS")
                Button(
                    onClick = { if (hasSource) onTogglePlay() else onOpenTab(AuraTab.EXPLORE, ExploreSubTab.LIBRARY) },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg),
                    shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    Icon(
                        if (!hasSource) Icons.Rounded.LibraryMusic else if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        null, modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (!hasSource) "เปิดคลังเพลง" else if (isPlaying) "หยุดชั่วคราว" else "เล่นต่อ",
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeTile("คลังเพลง", "สแกนหรือเลือกไฟล์เพลง", Icons.Rounded.MusicNote, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.LIBRARY) }
                HomeTile("วิทยุ", "ฟังสถานีออนไลน์", Icons.Rounded.Radio, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.RADIO) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeTile("จับเสียงแอป", "จับเสียงจากแอปอื่น", Icons.Rounded.Headphones, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.CAPTURE) }
                HomeTile("ปรับแต่งเสียง", "DSP พร้อมใช้งาน", Icons.Rounded.Tune, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.DSP, null) }
            }
        }
        item {
            val dash = tokens.strong
            Row(
                Modifier.fillMaxWidth().drawBehind {
                    drawRoundRect(
                        dash, cornerRadius = CornerRadius(18.dp.toPx()),
                        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                    )
                }.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Rounded.SportsEsports, null, tint = tokens.textMuted, modifier = Modifier.size(28.dp))
                Column {
                    Text("เกม · เร็ว ๆ นี้", color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("พื้นที่สำรองสำหรับเกมใน AURA OS", color = tokens.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun HomeTile(
    title: String, sub: String, icon: ImageVector, tokens: AuraThemeTokens, alpha: Float,
    mod: Modifier, onClick: () -> Unit
) {
    AuraGlassCard(tokens = tokens, alpha = alpha, modifier = mod.height(128.dp).clickable { onClick() }, paddingValues = PaddingValues(14.dp)) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tokens.elevated)
                .border(1.dp, tokens.hairline, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = tokens.textPrimary, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.weight(1f))
        Text(title, color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sub, color = tokens.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ArrowForward, null, tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
        }
    }
}
