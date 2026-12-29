package com.zirakusa.gatewayhub.assistant

/** A family app the assistant knows: its ids (release and test builds), its name and what people call it. */
data class FamilyApp(val id: String, val name: String, val packages: List<String>, val aliases: List<String>,
    /** A screen inside another app's package (Contactos lives in Teléfono): opened by its class, not the package's icon. */
    val activity: String? = null)

private const val GIGAS_SHORTCUT = "com.zirakusa.gigas.Atajo"

/** The family, and which app does each action. Pure. */
object Catalog {
    // «Lucía Prueba» was folded into Arka (0.1.0): one app, so Stone is always the regular one (or its Kotlin preview).
    private val stonePackages = listOf("com.zirakusa.stone", "com.zirakusa.stone.kotlin.preview")
    internal val stoneMcpPackages = stonePackages

    val apps = listOf(
        FamilyApp("stone", "Stone", stonePackages, listOf("stone", "musica", "reproductor", "canciones")),
        FamilyApp("video", "Stone Video", listOf("com.zirakusa.stone.video"), listOf("stone video", "videos", "video")),
        FamilyApp("luma", "Luma", listOf("app.luma.gallery"), listOf("luma", "galeria", "fotos", "imagenes")),
        FamilyApp("camara", "Cámara", listOf("com.zirakusa.camara"), listOf("camara")),
        FamilyApp("reloj", "Reloj", listOf("com.zirakusa.reloj"), listOf("reloj", "alarmas", "cronometro", "temporizador")),
        FamilyApp("calendario", "Calendario", listOf("com.zirakusa.calendario"), listOf("calendario", "agenda")),
        FamilyApp("clima", "Clima", listOf("com.zirakusa.clima"), listOf("clima", "tiempo")),
        FamilyApp("notas", "Notas", listOf("com.zirakusa.notas"), listOf("notas", "tareas", "apuntes")),
        FamilyApp("filem", "Filem", listOf("com.zirakusa.filem"), listOf("filem", "archivos", "descargas")),
        FamilyApp("calculadora", "Calculadora", listOf("com.zirakusa.calculadora"), listOf("calculadora")),
        // Since Teléfono 0.3.0 Contactos is inside Teléfono; the old separate app still works when installed.
        FamilyApp("contactos", "Contactos", listOf("com.zirakusa.telefono", "com.zirakusa.contactos"), listOf("contactos", "agenda de contactos"),
            activity = "com.zirakusa.contactos.MainActivity"),
        FamilyApp("telefono", "Teléfono", listOf("com.zirakusa.telefono"), listOf("telefono", "llamadas", "marcador")),
        FamilyApp("sms", "SMS", listOf("com.zirakusa.sms"), listOf("sms", "mensajes")),
        FamilyApp("qr", "QR", listOf("com.zirakusa.qr"), listOf("qr", "lector de qr", "codigos")),
        FamilyApp("redes", "Redes", listOf("com.zirakusa.redes"), listOf("redes", "analizar redes", "wifi", "internet")),
        FamilyApp("brujula", "Brújula", listOf("com.zirakusa.brujula"), listOf("brujula")),
        // «Nivel» until 0.10.0; since 1.0.0 the phone shows «Herramientas» (same package and tools).
        FamilyApp("nivel", "Herramientas", listOf("com.zirakusa.nivel"), listOf("herramientas", "nivel", "nivel de burbuja")),
        FamilyApp("grabadora", "Grabadora", listOf("com.zirakusa.grabadora"), listOf("grabadora", "grabaciones", "notas de voz")),
        FamilyApp("walkie", "Walkie-Talkie", listOf("com.zirakusa.walkie"), listOf("walkie talkie", "walkie", "intercomunicador")),
        FamilyApp("bench", "Stone Bench", listOf("com.zirakusa.stone.bench"), listOf("stone bench", "bench")),
        FamilyApp("focus", "Stone Focus", listOf("com.zirakusa.focus"), listOf("stone focus", "focus")),
        // Since 0.7.0 Gigas is one app, the seller's; the customer's is no longer published but still works when installed.
        FamilyApp("gigas", "Gigas", listOf("com.zirakusa.gigas"), listOf("gigas de cliente")),
        FamilyApp("ventas", "Gigas", listOf("com.zirakusa.gigas.vendedor"), listOf("gigas vendedor", "vendedor de gigas")),
        FamilyApp("inicio", "Inicio", listOf("com.zirakusa.launcher"), listOf("inicio", "launcher")),
    )

    /** Screens of an app that a phrase opens. Only the screen: choosing, paying and charging stay with the person's finger (Gigas 0.6.0). */
    private val screens = listOf(
        FamilyApp("gigas_abrir", "Gigas", listOf("com.zirakusa.gigas.vendedor", "com.zirakusa.gigas"), listOf("gigas", "mis gigas")),
        // The customer's app asks for a recharge; the seller's opens its scanner, to recharge the code it reads.
        FamilyApp("gigas_recarga", "Gigas", listOf("com.zirakusa.gigas", "com.zirakusa.gigas.vendedor"), listOf("recarga de gigas", "una recarga", "recarga de internet"), activity = GIGAS_SHORTCUT),
        FamilyApp("ventas_escaner", "Gigas", listOf("com.zirakusa.gigas.vendedor"), listOf("escaner de gigas", "escaner de ventas", "escaner para cobrar"), activity = GIGAS_SHORTCUT),
    )
    private val named = apps + screens

    /** The app that does an action (null: the assistant itself answers). */
    fun appFor(a: Action): FamilyApp? = when (a) {
        Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA -> byId("stone")
        Action.ALARM, Action.TIMER -> byId("reloj")
        Action.CALL, Action.CALL_SPEAKER, Action.ANSWER, Action.HANG_UP -> byId("telefono")
        Action.MESSAGE -> byId("sms")
        Action.WEATHER -> byId("clima")
        Action.AGENDA -> byId("calendario")
        Action.PHOTO -> byId("camara")
        Action.SCAN -> byId("qr")
        Action.SPEED -> byId("redes")
        Action.COUNT, Action.NOTE -> byId("notas")
        else -> null
    }

    fun byId(id: String) = named.first { it.id == id }
    /** The app whose own icon a package is (Teléfono, not the Contactos screen inside it). */
    fun byPackage(pkg: String) = apps.firstOrNull { pkg in it.packages && it.activity == null } ?: apps.firstOrNull { pkg in it.packages }

    /** The app named in a phrase: the longest alias that appears as whole words («stone video» before «stone»). */
    fun find(text: String): FamilyApp? = named.flatMap { a -> a.aliases.map { it to a } }.sortedByDescending { it.first.length }
        .firstOrNull { (alias, _) -> Regex("(^| )${Regex.escape(alias)}( |$)").containsMatchIn(text) }?.second
}
