package com.hanacx.aura.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.AuraThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** The station list currently shown in Explore → Radio, so the mini player can step to the previous/next station. */
object RadioQueue { @Volatile var list: List<WebStation> = emptyList() }

data class WebStation(val name: String, val url: String, val icon: String, val country: String, val tags: String, val codec: String, val bitrate: Int)

private fun JSONObject.station() = WebStation(
    optString("name").trim(), optString("url_resolved").ifBlank { optString("url") }, optString("favicon"),
    optString("countrycode"), optString("tags"), optString("codec"), optInt("bitrate")
)
private fun WebStation.json() = JSONObject().put("name", name).put("url", url).put("favicon", icon)
    .put("countrycode", country).put("tags", tags).put("codec", codec).put("bitrate", bitrate)
private fun parse(text: String) = JSONArray(text).let { a -> List(a.length()) { a.getJSONObject(it).station() } }.filter { it.url.startsWith("http") }

private val FALLBACK = listOf(
    WebStation("SomaFM: Groove Salad", "https://ice1.somafm.com/groovesalad-256-mp3", "https://somafm.com/img3/groovesalad-400.jpg", "US", "ambient, chillout", "MP3", 256),
    WebStation("Radio Paradise Main Mix", "https://stream.radioparadise.com/aac-320", "https://radioparadise.com/apple-touch-icon.png", "US", "rock, pop, indie", "AAC", 320),
    WebStation("Asia DREAM Radio - J-Pop Hits", "https://igor.torontocast.com:1025/;", "", "JP", "jpop, anime", "MP3", 128),
    WebStation("Shonan Beach FM 78.9", "https://shonanbeachfm.out.airtime.pro/shonanbeachfm_a", "", "JP", "jazz, chill", "MP3", 128),
    WebStation("Big B Radio - K-Pop", "https://antares.dribbcast.com/proxy/kpop?mp=/s", "", "KR", "kpop, pop", "MP3", 128),
    WebStation("Bangkok Chill & Lounge FM", "https://ice1.somafm.com/lush-128-aac", "", "TH", "chill, lounge", "AAC", 128),
    WebStation("AnimeAMAZE", "https://radio.animeamaze.net:8443/AnimeAMAZE64", "", "GLOBAL", "anime, anisong", "AAC", 64)
)

private fun download(url: String, limit: Int): ByteArray {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 5000; c.readTimeout = 5000
    c.setRequestProperty("User-Agent", "AuraOS/1.0")
    try {
        check(c.responseCode == 200)
        c.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
            while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); check(out.size() <= limit) }
            return out.toByteArray()
        }
    } finally { c.disconnect() }
}

private suspend fun search(country: String, tag: String, query: String): List<WebStation>? = withContext(Dispatchers.IO) {
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    val q = buildString {
        append("hidebroken=true&order=clickcount&reverse=true&limit=80")
        if (country != "GLOBAL") append("&countrycode=$country")
        if (tag.isNotEmpty()) append("&tag=${enc(tag)}")
        if (query.isNotBlank()) append("&name=${enc(query.trim())}")
    }
    // Ask every mirror at once and take the first useful answer (the slowest/dead host no longer sets the wait time);
    // remember good answers so the list still opens when the network is down.
    val key = "$country|$tag|${query.trim().lowercase()}"
    val live: List<WebStation>? = kotlinx.coroutines.coroutineScope {
        val results = kotlinx.coroutines.channels.Channel<List<WebStation>?>(4)
        val hosts = listOf("all", "de1", "de2", "nl1", "at1", "fi1")
        val jobs = hosts.map { host ->
            launch {
                results.trySend(runCatching { parse(String(download("https://$host.api.radio-browser.info/json/stations/search?$q", 2_000_000))) }.getOrNull())
            }
        }
        var found: List<WebStation>? = null
        repeat(hosts.size) {
            if (found == null) { val r = results.receive(); if (!r.isNullOrEmpty()) found = r }
        }
        jobs.forEach { it.cancel() }
        found
    }
    if (live != null) { synchronized(searchCache) { searchCache.put(key, live) }; live }
    else synchronized(searchCache) { searchCache.get(key) }
}

private val searchCache = LruCache<String, List<WebStation>>(24)

private val logos = LruCache<String, ImageBitmap>(80)
private val logoMiss = HashSet<String>()

private fun logoCandidates(url: String): List<String> {
    val u = url.trim()
    val out = ArrayList<String>()
    if (u.startsWith("http")) { out += u.replaceFirst("http://", "https://"); if (u.startsWith("http://")) out += u }
    return out
}

private fun decodeLogo(b: ByteArray): ImageBitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(b, 0, b.size, o)
    if (o.outWidth <= 0) return null
    o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 256); o.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(b, 0, b.size, o)?.asImageBitmap()
}

/** Station logo (favicon) with https upgrade, shared by the radio list and the Now Playing page. */
@Composable
fun rememberRadioLogo(url: String?): ImageBitmap? {
    val key = url?.trim().orEmpty()
    val bmp by produceState(logos.get(key.ifBlank { "-" }), key) {
        if (key.isBlank()) { value = null; return@produceState }
        value = logos.get(key) ?: withContext(Dispatchers.IO) {
            if (synchronized(logoMiss) { key in logoMiss }) return@withContext null
            var r: ImageBitmap? = null
            for (c in logoCandidates(key)) {
                r = runCatching { decodeLogo(download(c, 800_000)) }.getOrNull()
                if (r != null) break
            }
            if (r != null) logos.put(key, r) else synchronized(logoMiss) { logoMiss += key }
            r
        }
    }
    return bmp
}

@Composable
private fun Logo(url: String, tokens: AuraThemeTokens, playing: Boolean) {
    val b = rememberRadioLogo(url)
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(tokens.elevated), contentAlignment = Alignment.Center) {
        if (b != null) Image(b, null, Modifier.fillMaxSize())
        else Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.Radio, null, tint = tokens.accent)
        if (b != null && playing) Box(Modifier.align(Alignment.BottomEnd).padding(2.dp).size(14.dp).clip(CircleShape).background(tokens.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.GraphicEq, null, tint = tokens.accentFg, modifier = Modifier.size(10.dp))
        }
    }
}

private val COUNTRIES = listOf(
    "FAV" to "⭐ โปรด", "TH" to "🇹🇭 ไทย", "US" to "🇺🇸 สหรัฐฯ", "JP" to "🇯🇵 ญี่ปุ่น", "KR" to "🇰🇷 เกาหลี", "ID" to "🇮🇩 อินโดนีเซีย",
    "TW" to "🇹🇼 ไต้หวัน", "GB" to "🇬🇧 อังกฤษ", "DE" to "🇩🇪 เยอรมนี", "FR" to "🇫🇷 ฝรั่งเศส", "BR" to "🇧🇷 บราซิล", "CA" to "🇨🇦 แคนาดา", "GLOBAL" to "🌍 ทั่วโลก"
)
private val GENRES = listOf(
    "all" to "ทั้งหมด", "hifi" to "Hi-Fi ≥192k", "pop" to "Pop", "jazz" to "Jazz", "ambient" to "Lo-Fi / Ambient",
    "electronic" to "EDM", "anime" to "Anime", "jpop" to "J-Pop", "kpop" to "K-Pop", "news" to "News / Talk"
)

@Composable
fun Chip(label: String, sel: Boolean, tokens: AuraThemeTokens, onClick: () -> Unit) {
    Text(
        label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(if (sel) tokens.accent else tokens.elevated)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

@Composable
fun RadioScreen(activeUrl: String?, tokens: AuraThemeTokens, alpha: Float, onPlay: (WebStation) -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("aura_radio", Context.MODE_PRIVATE)
    var favs by remember { mutableStateOf(runCatching { parse(prefs.getString("stations", "[]")!!) }.getOrDefault(emptyList())) }
    var country by remember { mutableStateOf("TH") }
    var genre by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var stations by remember { mutableStateOf<List<WebStation>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }

    LaunchedEffect(country, genre, submitted) {
        offline = false
        if (country == "FAV") return@LaunchedEffect
        loading = true
        val result = search(country, if (genre == "all" || genre == "hifi") "" else genre, submitted)
        offline = result == null
        stations = result ?: FALLBACK.filter { country == "GLOBAL" || it.country == country }
        loading = false
    }
    val shown = (if (country == "FAV") favs else stations).filter { genre != "hifi" || it.bitrate >= 192 }
    androidx.compose.runtime.SideEffect { RadioQueue.list = shown }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            COUNTRIES.forEach { (id, label) -> Chip(label, id == country, tokens) { country = id } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GENRES.forEach { (id, label) -> Chip(label, id == genre, tokens) { genre = id } }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("ค้นหาคลื่นวิทยุ...", fontSize = 13.sp) },
            trailingIcon = { IconButton(onClick = { submitted = query }) { Icon(Icons.Rounded.Search, "ค้นหา", tint = tokens.accent) } }
        )
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = tokens.accent)
        if (offline) Text("เชื่อมต่อรายชื่อสถานีไม่ได้ แสดงสถานีสำรอง", color = tokens.textSecondary, fontSize = 11.sp)
        if (!loading && shown.isEmpty()) Text("ไม่พบสถานี", color = tokens.textSecondary, fontSize = 13.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown) { st ->
                val cur = st.url == activeUrl
                val fav = favs.any { it.url == st.url }
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(tokens.surface.copy(alpha = alpha))
                        .border(1.dp, if (cur) tokens.accent else tokens.hairline, shape).clickable { onPlay(st) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Logo(st.icon, tokens, cur)
                    Column(Modifier.weight(1f)) {
                        Text(st.name, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${st.country} • ${st.codec} ${st.bitrate}k • ${st.tags}", color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = {
                        favs = if (fav) favs.filter { it.url != st.url } else favs + st
                        prefs.edit().putString("stations", JSONArray(favs.map { it.json() }).toString()).apply()
                    }) { Icon(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, "โปรด", tint = tokens.accent) }
                }
            }
        }
    }
}
