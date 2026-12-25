package com.zirakusa.gatewayhub.revisar

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.revisar.Manifiesto.Componente
import com.zirakusa.gatewayhub.revisar.Manifiesto.Tipo

/**
 * De permisos y componentes a palabras de persona. Cada cosa lleva la prueba, y dice «puede»: lo que una app declara es lo
 * que Android le deja pedir, no lo que hace.
 */
internal object Poderes {
    /** [CONTROL]: deja mandar en el teléfono o ver lo de otras apps. [DELICADO]: datos o gastos de la persona. */
    enum class Peso { CONTROL, DELICADO, NORMAL }
    class Poder(val id: String, val peso: Peso, val frase: String, val pruebas: List<String>)
    class Senal(val id: String, val frase: String, val poderes: List<String>)

    private class Regla(val id: String, val peso: Peso, val frase: Dos, val permisos: List<String> = emptyList(), val componente: ((Componente) -> Boolean)? = null)

    private const val A = "android.permission."
    private fun p(id: String, peso: Peso, es: String, en: String, vararg permisos: String) = Regla(id, peso, Dos(es, en), permisos.map { if ('.' in it) it else A + it })
    private fun c(id: String, peso: Peso, es: String, en: String, vararg permisos: String, si: (Componente) -> Boolean) = Regla(id, peso, Dos(es, en), permisos.map { A + it }, si)
    private fun Componente.pide(cual: String) = permiso == A + cual

    private val reglas = listOf(
        c("accesibilidad", Peso.CONTROL, "Leer lo que hay en la pantalla y tocar por ti, en cualquier app, si le activas la Accesibilidad.",
            "Read what is on the screen and tap for you, in any app, if you turn on its Accessibility service.") {
            it.tipo == Tipo.SERVICIO && (it.pide("BIND_ACCESSIBILITY_SERVICE") || "android.accessibilityservice.AccessibilityService" in it.acciones) },
        c("administrador", Peso.CONTROL, "Ser administradora del teléfono: según lo que pida, bloquearlo o borrarlo entero, y no dejarse desinstalar hasta que se lo quites.",
            "Be a device administrator: depending on what it asks for, lock the phone or erase it, and refuse to be uninstalled until you remove that.") {
            it.tipo == Tipo.RECEPTOR && (it.pide("BIND_DEVICE_ADMIN") || "android.app.action.DEVICE_ADMIN_ENABLED" in it.acciones) },
        c("avisos", Peso.CONTROL, "Leer las notificaciones de todas las apps, también las que traen códigos, si le das ese acceso.",
            "Read the notifications of every app, including those with codes, if you give it that access.") {
            it.tipo == Tipo.SERVICIO && (it.pide("BIND_NOTIFICATION_LISTENER_SERVICE") || "android.service.notification.NotificationListenerService" in it.acciones) },
        p("encima", Peso.CONTROL, "Dibujar encima de otras apps: podría tapar o imitar una pantalla.", "Draw over other apps: it could cover or imitate a screen.", "SYSTEM_ALERT_WINDOW"),
        p("instalar", Peso.CONTROL, "Pedirte instalar otras apps.", "Ask you to install other apps.", "REQUEST_INSTALL_PACKAGES", "INSTALL_PACKAGES"),
        c("pantalla", Peso.CONTROL, "Grabar o transmitir la pantalla, si le dices que sí cada vez.", "Record or cast the screen, if you say yes each time.", "FOREGROUND_SERVICE_MEDIA_PROJECTION") {
            it.tipo == Tipo.SERVICIO && it.primerPlano and 0x20 != 0 },
        c("teclado", Peso.CONTROL, "Ser tu teclado: vería lo que escribes con él.", "Be your keyboard: it would see what you type with it.") { it.tipo == Tipo.SERVICIO && it.pide("BIND_INPUT_METHOD") },
        c("vpn", Peso.CONTROL, "Hacer pasar por ella toda la conexión del teléfono (VPN), si lo aceptas.", "Route the phone’s whole connection through itself (VPN), if you accept.") { it.tipo == Tipo.SERVICIO && it.pide("BIND_VPN_SERVICE") },
        c("rellenar", Peso.CONTROL, "Rellenar o guardar contraseñas en otras apps, si la eliges para eso.", "Fill in or save passwords in other apps, if you choose it for that.") {
            it.tipo == Tipo.SERVICIO && (it.pide("BIND_AUTOFILL_SERVICE") || it.pide("BIND_CREDENTIAL_PROVIDER_SERVICE")) },
        c("asistente", Peso.CONTROL, "Ser el asistente del teléfono, si la eliges para eso.", "Be the phone’s assistant, if you choose it for that.") { it.tipo == Tipo.SERVICIO && it.pide("BIND_VOICE_INTERACTION") },
        p("sistema", Peso.CONTROL, "Cambiar ajustes protegidos o tocar otras apps: son permisos que Android solo da a apps del sistema o desde una computadora.",
            "Change protected settings or act on other apps: Android only gives these permissions to system apps or from a computer.",
            "WRITE_SECURE_SETTINGS", "DELETE_PACKAGES", "READ_LOGS", "INJECT_EVENTS", "MASTER_CLEAR", "REBOOT", "GRANT_RUNTIME_PERMISSIONS", "FORCE_STOP_PACKAGES", "INTERACT_ACROSS_USERS_FULL"),

        p("leer_sms", Peso.DELICADO, "Leer tus SMS, también los que traen códigos.", "Read your SMS, including those with codes.", "READ_SMS"),
        p("recibir_sms", Peso.DELICADO, "Enterarse de cada SMS en cuanto llega y leerlo.", "See and read each SMS as it arrives.", "RECEIVE_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH"),
        p("enviar_sms", Peso.DELICADO, "Enviar SMS, que pueden costar dinero.", "Send SMS, which may cost money.", "SEND_SMS"),
        p("llamar", Peso.DELICADO, "Llamar sin pasar por el marcador, o contestar y colgar.", "Call without going through the dialer, or answer and hang up.", "CALL_PHONE", "ANSWER_PHONE_CALLS"),
        c("registro", Peso.DELICADO, "Ver a quién llamas y quién te llama.", "See who you call and who calls you.", "READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS") {
            it.tipo == Tipo.SERVICIO && it.pide("BIND_SCREENING_SERVICE") },
        p("contactos", Peso.DELICADO, "Leer o cambiar tus contactos.", "Read or change your contacts.", "READ_CONTACTS", "WRITE_CONTACTS"),
        p("microfono", Peso.DELICADO, "Usar el micrófono.", "Use the microphone.", "RECORD_AUDIO"),
        p("camara", Peso.DELICADO, "Usar la cámara.", "Use the camera.", "CAMERA"),
        p("ubicacion_siempre", Peso.DELICADO, "Saber dónde estás aunque no la estés usando.", "Know where you are even when you are not using it.", "ACCESS_BACKGROUND_LOCATION"),
        p("ubicacion", Peso.DELICADO, "Saber dónde estás.", "Know where you are.", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"),
        p("todos_archivos", Peso.DELICADO, "Leer, cambiar y borrar todos los archivos guardados en el teléfono.", "Read, change and delete all the files saved on the phone.", "MANAGE_EXTERNAL_STORAGE"),
        p("archivos", Peso.DELICADO, "Ver tus fotos, videos, música o archivos guardados.", "See your saved photos, videos, music or files.",
            "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED"),
        p("calendario", Peso.DELICADO, "Leer o cambiar tu calendario.", "Read or change your calendar.", "READ_CALENDAR", "WRITE_CALENDAR"),
        p("numero", Peso.DELICADO, "Saber tu número o si estás en una llamada.", "Know your number or whether you are on a call.", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "READ_PRIVILEGED_PHONE_STATE"),
        p("uso", Peso.DELICADO, "Ver qué apps usas y cuándo, si le das ese acceso.", "See which apps you use and when, if you give it that access.", "PACKAGE_USAGE_STATS"),
        p("apps", Peso.DELICADO, "Ver todas las apps que tienes instaladas.", "See every app you have installed.", "QUERY_ALL_PACKAGES"),
        p("salud", Peso.DELICADO, "Leer sensores o datos de salud y movimiento.", "Read health and motion sensors or data.", "BODY_SENSORS", "ACTIVITY_RECOGNITION", "HIGH_SAMPLING_RATE_SENSORS"),
        p("cuentas", Peso.DELICADO, "Ver qué cuentas hay en el teléfono.", "See which accounts are on the phone.", "GET_ACCOUNTS"),
        p("completa", Peso.DELICADO, "Abrir un aviso a pantalla completa, también con el teléfono bloqueado.", "Open a full-screen alert, even with the phone locked.", "USE_FULL_SCREEN_INTENT"),
        p("ajustes", Peso.DELICADO, "Cambiar ajustes del teléfono, si le das ese acceso.", "Change phone settings, if you give it that access.", "WRITE_SETTINGS"),
        p("desinstalar", Peso.DELICADO, "Pedirte desinstalar otras apps.", "Ask you to uninstall other apps.", "REQUEST_DELETE_PACKAGES"),
        p("no_molestar", Peso.DELICADO, "Cambiar «No molestar», si le das ese acceso.", "Change Do Not Disturb, if you give it that access.", "ACCESS_NOTIFICATION_POLICY"),
        c("inicio", Peso.DELICADO, "Ser tu pantalla de inicio, si la eliges para eso.", "Be your home screen, if you choose it for that.") { it.tipo == Tipo.ACTIVIDAD && "android.intent.category.HOME" in it.categorias },

        p("internet", Peso.NORMAL, "Usar internet: lo que pueda leer, también lo puede enviar.", "Use the internet: what it can read, it can also send.", "INTERNET"),
        c("arrancar", Peso.NORMAL, "Ponerse en marcha sola al encender el teléfono.", "Start by itself when the phone turns on.", "RECEIVE_BOOT_COMPLETED") {
            it.tipo == Tipo.RECEPTOR && ("android.intent.action.BOOT_COMPLETED" in it.acciones || "android.intent.action.LOCKED_BOOT_COMPLETED" in it.acciones) },
        p("segundo_plano", Peso.NORMAL, "Seguir trabajando cuando no la ves.", "Keep working when you don’t see it.", "FOREGROUND_SERVICE", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"),
        p("notificar", Peso.NORMAL, "Mostrarte notificaciones.", "Show you notifications.", "POST_NOTIFICATIONS"),
        p("cerca", Peso.NORMAL, "Buscar aparatos cercanos y conectarse a ellos (Bluetooth, Wi-Fi, NFC).", "Find nearby devices and connect to them (Bluetooth, Wi-Fi, NFC).",
            "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "CHANGE_WIFI_STATE", "NFC"),
        p("huella", Peso.NORMAL, "Pedirte la huella o la cara: la app no las ve, solo si acertaste.", "Ask for your fingerprint or face: the app never sees them, only whether they matched.", "USE_BIOMETRIC", "USE_FINGERPRINT"),
        p("alarmas", Peso.NORMAL, "Poner alarmas o avisos a una hora exacta.", "Set alarms or alerts at an exact time.", "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "com.android.alarm.permission.SET_ALARM"),
        p("cerrar", Peso.NORMAL, "Cerrar otras apps que estén en segundo plano.", "Close other apps in the background.", "KILL_BACKGROUND_PROCESSES"),
        p("comprar", Peso.NORMAL, "Ofrecer compras dentro de la app.", "Offer in-app purchases.", "com.android.vending.BILLING"),
        p("anuncios", Peso.NORMAL, "Usar el número de publicidad del teléfono (suele ser para anuncios).", "Use the phone’s advertising ID (usually for ads).", "com.google.android.gms.permission.AD_ID"),
    )
    /** Los nombres de permiso que Arka conoce: son los únicos que puede ver el modelo. */
    val conocidos: Set<String> = reglas.flatMap { it.permisos }.toSet()

    /** [sdk]: el Android de este teléfono; un permiso que la app solo pide a otros más viejos no cuenta. */
    fun de(permisos: Collection<Manifiesto.Permiso>, componentes: Collection<Componente>, sdk: Int): List<Poder> {
        val pedidos = permisos.filter { it.hasta == null || it.hasta >= sdk }.mapTo(LinkedHashSet()) { it.nombre }
        return reglas.mapNotNull { r ->
            val pruebas = r.permisos.filter { it in pedidos } + (r.componente?.let { si -> componentes.filter { !it.apagado && si(it) }.take(5).map { it.nombre } } ?: emptyList())
            if (pruebas.isEmpty()) null else Poder(r.id, r.peso, r.frase.toString(), pruebas)
        }
    }

    private class Junta(val id: String, val todos: List<Set<String>>, val frase: Dos)
    private fun j(id: String, es: String, en: String, vararg todos: String) = Junta(id, todos.map { it.split('|').toSet() }, Dos(es, en))
    private val juntas = listOf(
        j("mando", "Con Accesibilidad y a la vez ver la pantalla o ponerse encima, una app puede manejar el teléfono y taparlo mientras lo hace. También lo usan apps de ayuda a distancia y para personas con discapacidad.",
            "With Accessibility and also seeing the screen or drawing over it, an app can operate the phone and cover it meanwhile. Remote-help apps and apps for people with disabilities use this too.", "accesibilidad", "encima|pantalla"),
        j("codigos", "Puede leer códigos que te llegan (por SMS o notificación) y además manejar o tapar la pantalla. Es lo que haría falta para confirmar algo en tu nombre.",
            "It can read codes you receive (by SMS or notification) and also operate or cover the screen. That is what it would take to confirm something in your name.", "leer_sms|recibir_sms|avisos", "accesibilidad|encima|pantalla"),
        j("quedarse", "Puede manejar el teléfono y administrarlo, y con eso ponerte difícil quitarla.", "It can operate the phone and also make itself hard to remove.", "accesibilidad", "administrador"),
        j("traer", "Puede manejar la pantalla y pedir que se instalen otras apps: juntas, podría aceptar la instalación por ti.",
            "It can operate the screen and ask to install other apps: together, it could accept the installation for you.", "accesibilidad", "instalar"),
        j("sms_fuera", "Puede leer tus SMS y usar internet: podría enviarlos fuera.", "It can read your SMS and use the internet: it could send them elsewhere.", "leer_sms|recibir_sms", "internet"),
    )
    fun senales(poderes: List<Poder>): List<Senal> {
        val hay = poderes.mapTo(HashSet()) { it.id }
        return juntas.filter { j -> j.todos.all { it.any(hay::contains) } }.map { j -> Senal(j.id, j.frase.toString(), j.todos.flatten().filter(hay::contains).distinct()) }
    }
}
