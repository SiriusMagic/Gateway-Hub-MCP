package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * Gigas: what is left of the internet bought by the gigabyte, a customer's code, today's sales and what the sellers
 * owe (0.7.0), the report of a period and who is online (0.8.0). All of them only read: recharging and charging open the app's screen ([Parser]), so no AI moves money. Pure.
 */
object GigasSkills {
    private const val WHAT = "(?:gigas|megas|internet)"
    private val balance = Skills.r("(?:cuantas?|que) (?:gigas|megas) (?:me quedan?|tengo|quedan)|cuanto(?:s)? (?:de )?(?:internet|gigas|megas) (?:me queda|me quedan|tengo)|(?:cual es |como esta |dime )?mi saldo de $WHAT|" +
        "saldo de (?:mis |mi )?$WHAT|cuando (?:vencen|se vencen|se acaban) mis (?:gigas|megas)")
    private val today = Skills.r("(?:cuanto|cuantas (?:fichas|recargas)|que) (?:vendi|he vendido|vendimos|hemos vendido) hoy|(?:mis |las )?ventas de hoy|(?:como va|cuanto hay en) (?:mi |la )?caja(?: de hoy| del dia)?|(?:mi |la )?caja (?:de hoy|del dia)")
    // «Mira el código completo» is not a ticket: after a loose verb the code has to carry a digit.
    private val code = Skills.r("(?:(?:cuanto (?:le )?queda (?:a|al|en|a la|en el|en la)|saldo (?:de|del|de la)) (?:codigo|ficha|ticket)|(?:consulta|revisa|mira) (?:el|la) (?:codigo|ficha|ticket)(?= [a-z -]*[2-9])) ([a-z0-9]{4}[ -]?[a-z0-9]{4})")

    private val debts = Skills.r("(?:cuanto|quien(?:es)?) me deben? (?:los vendedores|mis vendedores|el vendedor|mi vendedor|de (?:cupo|fiado)|de cupo fiado|en gigas)|(?:que|cuales|cuantos) vendedores me deben|" +
        "(?:las )?deudas de (?:los|mis) vendedores|cuanto debo (?:de|del) (?:cupo|fiado|cupo fiado)|cuanto cupo debo")

    private const val PERIOD = "(esta semana|(?:en )?los ultimos 7 dias|(?:en )?este mes|(?:en )?el mes pasado)"
    private val report = Skills.r("(?:cuanto|cuantas fichas) (?:vendi|he vendido|vendimos|hemos vendido) $PERIOD|(?:el |mi |dame el |dime el )?reporte de (?:ventas|gigas|las ventas)(?: (?:de(?:l)? )?(.+))?|(?:mis |las )?ventas de(?:l)? (.+)")
    private val busy = Skills.r("a que horas? (?:hay|tengo) mas (?:gente|clientes|conectados)(?: (?:en|conectad[oa]s?) .+)?|(?:cual es )?(?:la|mi) hora pico(?: de (?:mi|la) (?:wifi|red))?")
    private val online = Skills.r("cuant(?:a gente|as personas|os clientes) (?:hay|esta|estan|tengo) conectad[oa]s?(?: ahora)?(?: (?:a|en) (?:mi|la) (?:wifi|red|internet))?(?: ahora)?|cuantos conectados (?:hay|tengo)(?: ahora)?|cuantos clientes tengo en linea")

    private fun period(said: String): String? = when (said.removePrefix("en ").removePrefix("de ").trim()) {
        "", "mes", "este mes" -> "month"
        "semana", "la semana", "esta semana", "los ultimos 7 dias" -> "week"
        "mes pasado", "el mes pasado" -> "last_month"
        else -> null
    }

    val all = listOf(
        Skill("ventas_report", "ventas", "Reporte de ventas") { s, _ ->
            if (busy.matches(s.t)) Args().put("period", "month")
            else report.matchEntire(s.t)?.let { m -> period(m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()) }?.let { Args().put("period", it) }
        },
        Skill("ventas_online", "ventas", "Conectados a mi wifi") { s, _ -> Args().takeIf { online.matches(s.t) } },
        Skill("gigas_balance", "gigas", "Gigas que me quedan") { s, _ -> Args().takeIf { balance.matches(s.t) } },
        Skill("ventas_code", "ventas", "Consultar una ficha") { s, _ ->
            code.matchEntire(s.t)?.let { m -> Args().put("code", m.groupValues[1].filter(Char::isLetterOrDigit).uppercase(Locale.ROOT)) }
        },
        Skill("ventas_today", "ventas", "Ventas de hoy") { s, _ -> Args().takeIf { today.matches(s.t) } },
        Skill("ventas_debts", "ventas", "Lo que deben los vendedores") { s, _ -> Args().takeIf { debts.matches(s.t) } },
    )
}

/** Only what Gigas answered; its example data is said to be an example. */
internal object GigasSpeech {
    fun say(tool: String, r: JSONObject): String? = when (tool) {
        "gigas_balance" -> demo(r) + left(r, true)
        "ventas_code" -> demo(r) + left(r, false)
        "ventas_today" -> demo(r) + sales(r)
        "ventas_debts" -> demo(r) + debts(r)
        "ventas_report" -> demo(r) + report(r)
        "ventas_online" -> demo(r) + online(r)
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

    private fun money(cents: Long) = String.format(Locale.US, "$%.2f", cents / 100.0)

    private fun debts(r: JSONObject): String {
        val cents = r.optLong("cents")
        if (r.optString("whose") == "seller") return if (cents <= 0) t("No debes nada de cupo.", "You owe nothing for quota.") else t("Debes ${money(cents)} de cupo fiado.", "You owe ${money(cents)} for quota on credit.")
        if (cents <= 0) return t("Ningún vendedor te debe.", "No seller owes you.")
        val list = r.optJSONArray("debtors")
        val who = (0 until (list?.length() ?: 0)).map { list!!.getJSONObject(it) }
        val first = who.take(3).joinToString(", ") { "${it.optString("name")}, ${money(it.optLong("cents"))}" }
        val more = if (who.size > 3) t(", y ${who.size - 3} más", ", and ${who.size - 3} more") else ""
        return t("Te deben ${money(cents)}: $first$more.", "You are owed ${money(cents)}: $first$more.")
    }

    private fun report(r: JSONObject): String {
        val n = r.optInt("sales")
        val (es, en) = when (r.optString("period")) { "week" -> "En los últimos 7 días" to "In the last 7 days"; "last_month" -> "El mes pasado" to "Last month"; else -> "Este mes" to "This month" }
        if (n == 0) return t("$es no hubo ventas.", "$en there were no sales.")
        val total = money(r.optLong("cents"))
        val list = r.optJSONArray("sellers")
        val best = (0 until (list?.length() ?: 0)).map { list!!.getJSONObject(it) }.filter { it.optLong("cents") > 0 }.maxByOrNull { it.optLong("cents") }
        val who = best?.let { t(" Quien más vendió fue ${it.optString("name")}, con ${money(it.optLong("cents"))}.", " The best seller was ${it.optString("name")}, with ${money(it.optLong("cents"))}.") }.orEmpty()
        val busy = long(r, "busiest_hour")?.let { t(" Hay más gente de $it a ${it + 2} h.", " It is busiest from $it:00 to ${it + 2}:00.") }.orEmpty()
        return t("$es: ${if (n == 1) "1 venta" else "$n ventas"} por $total.", "$en: ${if (n == 1) "1 sale" else "$n sales"}, $total.") + who + busy
    }

    private fun online(r: JSONObject): String {
        val now = r.optInt("now"); val more = now - r.optInt("week_ago"); val today = r.optInt("today")
        val es = when { more > 0 -> "$more más que"; more < 0 -> "${-more} menos que"; else -> "igual que" }
        val en = when { more > 0 -> "$more more than"; more < 0 -> "${-more} fewer than"; else -> "the same as" }
        return t("Hay ${if (now == 1) "1 persona conectada" else "$now personas conectadas"}, $es hace una semana a esta hora. Hoy pasaron $today.",
            "${if (now == 1) "1 person is" else "$now people are"} online, $en a week ago at this time. $today today.")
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
