package com.hanacx.aura.ui

import android.content.Context
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.hanacx.aura.model.AppLanguage
import org.json.JSONObject

/**
 * Thai / English / Japanese runtime translation, ported 1:1 from the web build's i18n block
 * (assets/i18n.json is extracted from the R130 HTML: exact rows, regex patterns, Thai-fragment fallback).
 * Every `Text(...)` in package com.hanacx.aura.ui (and files that import [Text] below) goes through [tr].
 */
object I18n {
    private const val PREFS = "hx_i18n"
    private const val KEY = "hx.lang"

    var lang by mutableStateOf(AppLanguage.TH)
        private set

    private val map = HashMap<String, List<String>>(2048)
    private class Pat(val re: Regex, val en: String, val ja: String)
    private val patterns = ArrayList<Pat>()
    private var frags: List<List<String>> = emptyList()
    private val cache = HashMap<String, String>(2048)
    private var loaded = false
    private val thai = Regex("[\\u0e00-\\u0e7f]")
    private val sep = Regex("\\s[·•—|]\\s|\\s/\\s")

    @Synchronized
    fun init(ctx: Context) {
        if (loaded) return
        try {
            val txt = ctx.assets.open("i18n.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val o = JSONObject(txt)
            val rows = o.getJSONArray("rows")
            val all = ArrayList<List<String>>(rows.length())
            for (i in 0 until rows.length()) {
                val r = rows.getJSONArray(i)
                val row = listOf(r.getString(0), r.getString(1), r.getString(2))
                all.add(row)
                row.forEach { s -> if (!map.containsKey(s)) map[s] = row }
            }
            val ps = o.getJSONArray("patterns")
            for (i in 0 until ps.length()) {
                val p = ps.getJSONArray(i)
                runCatching { patterns.add(Pat(Regex(p.getString(0)), p.getString(1), p.getString(2))) }
            }
            frags = all.filter { thai.findAll(it[0]).count() >= 6 && it[0].length < 200 }
                .sortedByDescending { it[0].length }
            loaded = true
        } catch (_: Throwable) { /* no table → UI stays in source (Thai) text */ }
        val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        lang = AppLanguage.entries.firstOrNull { it.code == saved } ?: run {
            val sys = java.util.Locale.getDefault().language
            AppLanguage.entries.firstOrNull { it.code == sys } ?: AppLanguage.TH
        }
    }

    fun setLanguage(ctx: Context, l: AppLanguage) {
        lang = l
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, l.code).apply()
    }

    private fun idx(l: AppLanguage) = when (l) { AppLanguage.TH -> 0; AppLanguage.EN -> 1; AppLanguage.JA -> 2 }

    /** Translate [src] into the current language. Reads the language state, so callers recompose on change. */
    fun tr(src: String): String {
        val l = lang
        if (!loaded || src.isEmpty()) return src
        val ck = "${l.code}|$src"
        synchronized(cache) { cache[ck]?.let { return it } }
        val out = compute(src, l)
        synchronized(cache) { if (cache.size > 6000) cache.clear(); cache[ck] = out }
        return out
    }

    private fun compute(src: String, l: AppLanguage): String {
        val t = src.trim()
        if (t.isEmpty()) return src
        val i = idx(l)
        map[t]?.let { return src.replace(t, it[i]) }
        if (l == AppLanguage.TH) return src
        for (p in patterns) {
            if (p.re.matches(t)) return src.replace(t, p.re.replace(t, if (i == 1) p.en else p.ja))
        }
        if (thai.containsMatchIn(t)) {
            var c = t
            for (f in frags) if (c.contains(f[0])) c = c.replace(f[0], f[i])
            if (thai.containsMatchIn(c)) {
                val sb = StringBuilder()
                var last = 0
                fun tok(s: String) { val tt = s.trim(); val r = map[tt]; sb.append(if (r != null && tt.isNotEmpty()) s.replace(tt, r[i]) else s) }
                for (m in sep.findAll(c)) { tok(c.substring(last, m.range.first)); sb.append(m.value); last = m.range.last + 1 }
                tok(c.substring(last))
                c = sb.toString()
            }
            if (c != t) return src.replace(t, c)
        }
        return src
    }
}

fun tr(s: String): String = I18n.tr(s)

/** Drop-in for material3 Text(String): same parameters, text translated to the selected language. */
@androidx.compose.runtime.Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current
) {
    androidx.compose.material3.Text(
        text = I18n.tr(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
        fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
        textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines,
        minLines = minLines, onTextLayout = onTextLayout, style = style
    )
}
