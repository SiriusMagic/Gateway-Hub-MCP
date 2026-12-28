package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * Gigas and Gigas Vendedor 0.6.0: what is left of the internet bought by the gigabyte, a customer's code and today's
 * sales. All of them only read: recharging and charging open the app's screen ([Parser]), so no AI moves money. Pure.
 */
object GigasSkills {
    private const val WHAT = "(?:gigas|megas|internet)"
    private val balance = Skills.r("(?:cuantas?|que) (?:gigas|megas) (?:me quedan?|tengo|quedan)|cuanto(?:s)? (?:de )?(?:internet|gigas|megas) (?:me queda|me quedan|tengo)|(?:cual es |como esta |dime )?mi saldo de $WHAT|" +
        "saldo de (?:mis |mi )?$WHAT|cuando (?:vencen|se vencen|se acaban) mis (?:gigas|megas)")
    private val today = Skills.r("(?:cuanto|cuantas (?:fichas|recargas)|que) (?:vendi|he vendido|vendimos|hemos vendido) hoy|(?:mis |las )?ventas de hoy|(?:como va|cuanto hay en) (?:mi |la )?caja(?: de hoy| del dia)?|(?:mi |la )?caja (?:de hoy|del dia)")
    // «Mira el código completo» is not a ticket: after a loose verb the code has to carry a digit.
    private val code = Skills.r("(?:(?:cuanto (?:le )?queda (?:a|al|en|a la|en el|en la)|saldo (?:de|del|de la)) (?:codigo|ficha|ticket)|(?:consulta|revisa|mira) (?:el|la) (?:codigo|ficha|ticket)(?= [a-z -]*[2-9])) ([a-z0-9]{4}[ -]?[a-z0-9]{4})")

    val all = listOf(
        Skill("gigas_balance", "gigas", "Gigas que me quedan") { s, _ -> Args().takeIf { balance.matches(s.t) } },
        Skill("ventas_code", "ventas", "Consultar una ficha") { s, _ ->
            code.matchEntire(s.t)?.let { m -> Args().put("code", m.groupValues[1].filter(Char::isLetterOrDigit).uppercase(Locale.ROOT)) }
        },
        Skill("ventas_today", "ventas", "Ventas de hoy") { s, _ -> Args().takeIf { today.matches(s.t) } },
    )
}

/** Only what Gigas answered; its example data is said to be an example. */
internal object GigasSpeech {
    fun say(tool: String, r: JSONObject): String? = when (tool) {
        "gigas_balance" -> demo(r) + left(r, true)
        "ventas_code" -> demo(r) + left(r, false)
        "ventas_today" -> demo(r) + sales(r)
        else -> null
    }

    private fun demo(r: JSONObject) = if (r.optBoolean("demo")) t("Son datos de ejemplo. ", "This is example data. ") else ""
    private fun long(r: JSONObject, k: String): Long? = if (r.isNull(k)) null else r.optLong(k)

    private fun left(r: JSONObject, mine: Boolean): String {
        val bytes = long(r, "left_bytes")?.let { if (it >= 1_000_000_000) String.format(Locale.US, "%.2f GB", it / 1e9) else "${it / 1_000_000} MB" }
        val time = long(r, "left_seconds")?.let { s -> val h = s / 3600; val m = s % 3600 / 60; listOfNotNull(if (h > 0) "$h h" else null, if (m > 0 || h == 0L) "$m min" else null).joinToString(" ") }
        val what = listOfNotNull(bytes, time).joinToString(t(" y ", " and "))
        val ends = runCatching { LocalDate.parse(r.optString("expires")) }.getOrNull()?.let { t(" Vence el ${it.dayOfMonth} de ${MONTHS[it.monthValue - 1]}.", " It expires on ${it.month.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.dayOfMonth}.") }.orEmpty()
        return when (r.optString("state")) {
            "used_up" -> if (mine) t("Ya no te queda nada. Dime «recarga mis gigas» y te abro la recarga.", "You have nothing left. Say “recharge my gigas” and I’ll open it.") else t("Esa ficha ya no tiene saldo.", "That code has nothing left.")
            "expired" -> if (mine) t("Tus gigas ya vencieron.", "Your gigas have expired.") else t("Esa ficha ya venció.", "That code has expired.")
            "blocked" -> t("Ese código está bloqueado.", "That code is blocked.")
            "unsold" -> t("Esa ficha todavía no se ha vendido.", "That code has not been sold yet.")
            else -> when {
                what.isEmpty() -> t("No tiene límite.", "It is unlimited.")
                mine -> t("Te quedan $what.", "You have $what left.")
                else -> t("Le quedan $what.", "It has $what left.")
            } + ends
        }
    }

    private fun sales(r: JSONObject): String {
        val n = r.optInt("sales"); val money = String.format(Locale.US, "$%.2f", r.optLong("cents") / 100.0)
        val seller = r.optString("whose") == "seller"
        if (n == 0) return if (seller) t("Hoy todavía no has vendido.", "You have not sold anything today.") else t("Hoy todavía no hay ventas.", "There are no sales today yet.")
        val many = t(if (n == 1) "1 venta" else "$n ventas", if (n == 1) "1 sale" else "$n sales")
        return if (seller) t("Hoy llevas $many por $money.", "You have $many today, $money.") else t("Hoy el negocio lleva $many por $money.", "The business has $many today, $money.")
    }

    private val MONTHS = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
}
