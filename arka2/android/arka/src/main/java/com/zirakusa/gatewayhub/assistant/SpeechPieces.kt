package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.Idioma.t
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

// Numbers and lists as Lucía says them, shared by [EmtSpeech], [BuildSpeech] and [CompassSpeech]. Pure.
internal fun num(v: Double, decimals: Int = 1): String = java.math.BigDecimal(v).setScale(decimals, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().let { if (Idioma.ingles) it else it.replace('.', ',') }
internal fun degrees(v: Double) = "${num(v)} ${if (num(v) == "1") t("grado", "degree") else t("grados", "degrees")}"
/** Inches as on a tape, to the sixteenth: «7 3/8 pulgadas». */
internal fun inches(v: Double): String {
    val steps = Math.round(abs(v) * 16); val whole = steps / 16; var n = steps % 16; var d = 16L
    while (n > 0 && n % 2 == 0L) { n /= 2; d /= 2 }
    val text = if (n == 0L) "$whole" else if (whole == 0L) "$n/$d" else "$whole $n/$d"
    return (if (v < 0 && steps > 0) "-" else "") + text + if (steps in 1..16) t(" pulgada", " inch") else t(" pulgadas", " inches")
}
internal fun JSONArray?.items() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray?.texts() = if (this == null) emptyList() else (0 until length()).map { optString(it) }
internal fun JSONObject.number(k: String): Double? = (opt(k) as? Number)?.toDouble()?.takeIf { it.isFinite() }
internal fun some(what: List<String>, total: Int, max: Int = 5) = what.take(max).joinToString("; ") + if (total > max) t("; y ${total - max} más.", "; and ${total - max} more.") else "."
