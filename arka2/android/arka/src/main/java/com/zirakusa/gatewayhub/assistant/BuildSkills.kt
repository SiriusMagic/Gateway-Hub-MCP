package com.zirakusa.gatewayhub.assistant

import java.time.LocalDate

/**
 * Herramientas 1.1.0 (EMT bending, building calculators, the room by hand, materials and projects) and Brújula 1.1.0
 * (Alineación and Giro) as things to say. They read the phrase as it was said ([Said.raw]): once normalized, «2,5 m» and
 * «12 3/8"» are no longer one number. All of them only read or calculate. Pure; every phrase is in `BuildSkillsTest`.
 */
object BuildSkills {
    private val ROUTE = Lookup("level_emt_routes", "routes", "name", "route", "id", "route_id")
    private val PROJECT = Lookup("level_projects", "projects", "name", "project", "id", "project_id")
    private const val PHONE = "(?: (?:el |mi )?(?:telefono|celular|movil))?"

    private fun said(label: String, tool: String, app: String, call: String = tool, lookup: Lookup? = null, needs: String? = null, read: (Said) -> Args?) =
        Skill(tool, app, label, call, lookup = lookup, needs = needs) { s, _ -> if (s.raw == null) null else read(s) }
    private fun one(s: Said, pattern: String, key: String) = Skills.r(pattern).find(s.t)?.let { Args().put(key, s.group(it, 1).trim()) }
    private fun any(s: Said, vararg patterns: String) = patterns.any { Skills.r(it).matches(s.t) }

    val all = listOf(
        said("Doblar tubo EMT", "level_emt_bend", "nivel") { EmtOrder.read(it.raw!!) },
        said("Marcas de un tubo guardado", "level_emt_route", "nivel", "level_emt_routes", lookup = ROUTE) { s ->
            one(s, "(?:donde (?:marco|van las marcas de|doblo)|(?:dame |dime )?las marcas del?|como doblo) (?:el |mi )?(?:tubo |trabajo )?(?:guardado |llamado )?((?!tubos? |de |un |una |el |la )[a-z].*)", "route")
                // Measures in the name are a bend that was not understood, not a saved one; without «tubo» it could be anything.
                ?.takeIf { a -> s.t.contains(Regex("\\btubo\\b")) && !Regex("\\d+ .*\\d|\\b(?:arriba|abajo|derecha|izquierda|grados|pulgadas?)\\b").containsMatchIn(a.values["route"].toString()) }
        },
        said("Tubos guardados", "level_emt_routes", "nivel") { s ->
            Args().takeIf { any(s, "(?:que |mis |los |cuales )?(?:tubos|dobleces)(?: emt)?(?: tengo)? (?:guardados|doblados guardados)(?: en herramientas)?", "(?:mis|que) trabajos de (?:tubo|emt|doblado)(?: tengo)?") }
        },
        said("Calculadora de obra", "level_build_calc", "nivel") { BuildOrder.calc(it.raw!!) },
        said("Cuarto por sus paredes", "level_room", "nivel") { BuildMore.room(it.raw!!) },
        said("Lista de materiales", "level_materials", "nivel") { s ->
            when {
                any(s, "que (?:me |nos )?falta(?:n)?(?: por)? comprar(?: de (?:la lista de )?materiales| para la obra)?", "que materiales (?:me |nos )?faltan(?: por comprar)?", "materiales pendientes") ->
                    Args().put("pending_only", true)
                any(s, "(?:(?:lee|leeme|dime|muestrame|que hay en) )?(?:mi |la )?lista de materiales", "(?:que |mis )materiales(?: tengo)?(?: en la lista| apuntados)?") -> Args()
                else -> null
            }
        },
        said("Un proyecto de obra", "level_project", "nivel", "level_projects", lookup = PROJECT) { s ->
            one(s, "(?:que (?:hay|tengo|tiene|guarde) (?:en )?(?:el |mi )?|abre el |muestrame el |lee el )proyecto (?:de (?:la |el )?|llamado )?(.+)", "project")
        },
        said("Proyectos de obra", "level_projects", "nivel") { s -> Args().takeIf { any(s, "(?:que|mis|cuales) proyectos(?: de obra)?(?: tengo)?(?: guardados)?(?: en herramientas)?") } },
        said("Alineación", "compass_level", "brujula", needs = "aligned") { s ->
            when {
                any(s, "(?:esta |estoy )?alinead[oa]$PHONE(?: con (?:el|mi) rumbo)?", "esta$PHONE alineado(?: con (?:el|mi) rumbo)?",
                    "(?:que|cuanto) (?:me |le )?falta para (?:alinearlo|alinearme|alinear$PHONE|que (?:este|quede) alineado)", "como (?:lo alineo|alineo$PHONE)") -> Args().put("_ask", "aligned")
                any(s, "(?:cuanto|cuantos grados|hacia donde|para donde|a donde) (?:tengo que |debo |hay que |me falta )?(?:girar|giro|doy vuelta|girarme) para (?:volver|regresar|estar|ponerme) (?:al|en el|a mi|en mi) rumbo(?: fijado)?",
                    "cuanto (?:me )?falta para (?:volver al|el|mi) rumbo(?: fijado)?") -> Args().put("_ask", "turn")
                else -> null
            }
        },
        said("Giro", "compass_turn", "brujula") { s ->
            when {
                any(s, "cuantas vueltas (?:llevo|he dado|di|van|he girado)(?: en giro| en la brujula)?") -> "turns"
                any(s, "cuantas series(?: de giros?)? (?:hice|llevo|he hecho|van)(?: de giros?| en giro)?") -> "sets"
                any(s, "(?:cuanto|cuantos grados) (?:me )?(?:falta|faltan|queda|quedan)(?: por girar)? para (?:el|mi|llegar al|llegar a mi|completar el) (?:objetivo|giro)(?: del? giro)?",
                    "(?:cuanto|cuantos grados) me (?:falta|faltan) por girar") -> "left"
                any(s, "(?:cuanto|cuantos grados) (?:he girado|gire|llevo girados?|llevo de giro|he dado vuelta)(?: ya)?", "como va (?:el|mi) giro") -> "turned"
                else -> null
            }?.let { Args().put("_ask", it) }
        },
    )

    /** «Marca un tubo de media 12…» that no rule understood: never a call with those numbers («marca a Ana» still is). Asked only where [Parser] would call. */
    fun unclear(t: String) = Skills.r("marca (?!al? )(?:.* )?(?:tubo|emt|conduit|stub|desvio|offset|silla)\\b.*\\d.*").matches(t)

    /** The skill [raw] asks for: looked at before anything else, because the rest of the rules lose the decimals and the fractions. */
    fun find(raw: String, today: LocalDate): Pair<Skill, Args>? =
        Said(Words.normalize(raw), raw).let { said -> all.firstNotNullOfOrNull { s -> s.args(said, today)?.let { s to it } } }
}
