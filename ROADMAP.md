# Arka: lo que falta y lo que no se hará

Solo lo pendiente; lo hecho está en `CHANGELOG.md`. Una línea por cada función de prioridad A de las dos
especificaciones de referencia que Arka 1.1.0 no tiene (o tiene a medias), con su motivo.

## De PocketPal (prioridad A)

- Buscar GGUF libremente en Hugging Face (3): hoy se añade por repositorio `autor/modelo`; la búsqueda libre queda para
  otra versión (pantalla y filtros propios).
- Ampliar el contexto cuando se llena (10): la estimación «cabe / justo / no cabe» ya está; ampliar en caliente obliga a
  recargar el modelo a media conversación.
- Decodificación especulativa (12): necesita un segundo modelo en memoria; en teléfonos de 6–8 GB no compensa todavía.
- Capas en GPU (6): la build de llama.cpp de Arka es solo CPU (Vulkan/OpenCL sin probar en los teléfonos de la familia).
- Estimación de memoria leída del GGUF (10): hoy se estima por el tamaño del archivo, no por sus capas.

## De la especificación de agente (prioridad A)

- Catálogo de modelos de cada proveedor (2): Arka ya no lleva proveedores; en «Salida a internet» se escribe el modelo.
- Grupos de modelos con respaldo y reparto (3): un modelo por chat; el respaldo automático queda para otra versión.
- Nivel de razonamiento para la API (4): el «Pensar» está solo en el modelo del teléfono; cada API lo pide distinto.
- Bucle de agente más largo y «Parar» por paso (5): sigue el límite de pasos actual; subirlo aumenta el coste.
- Terminal Linux aislado y variables de entorno (6, 40): PRoot/BusyBox son GPL y pesan cientos de MB; además ejecutaría código.
- Herramientas de archivos, explorador y carpetas montadas (7, 8, 9): darían a un modelo lectura y escritura de archivos
  de la persona; necesita un modelo de permisos por carpeta que aún no existe.
- Navegador para el agente (10): choca con la regla «nada de fetch a URLs que mande la IA».
- Cliente MCP por STDIO (11): ejecutaría procesos en el teléfono; Arka solo habla HTTPS con servidores que añade la persona, con la salida encendida.
- Subagentes (15): más llamadas y más superficie sin una necesidad clara en el teléfono.
- Tarjetas con opciones y tiempo límite (17): hoy la tarjeta es «Confirmar» / «Cancelar».
- Permisos por herramienta permitir/preguntar/negar (18): hoy «de confianza» o «Confirmar» por herramienta de servidor;
  el «negar» por herramienta queda pendiente.
- Gestión de chats: fijar, grupos, títulos editables (19): hoy recientes por fecha, búsqueda y borrar.
- Editar mensaje y resumir (20): hoy copiar, regenerar y leer en voz alta.
- Compactar el contexto con un resumen (21): resumir exige otra llamada al modelo y decidir qué se pierde.
- Exportar como imagen larga o JSON e importar chats (22): hoy texto, PDF y compartir; la copia de seguridad guarda
  y restaura los chats, pero no hay importación de un chat suelto ni exportación JSON de uno.
- Personalidad completa (personas con nombre, avatar y varias por chat): hoy el tono (Natural, Cálido, Directo) y el
  prompt de sistema por modelo; las personas guardadas quedan para otra versión.
- Resaltado de sintaxis en los bloques de código (24): hoy el código va en monoespaciada sin colores (un resaltador
  por lenguaje es otra dependencia).
- Fórmulas en Markdown (24): el Markdown básico ya está; LaTeX necesita un motor de fórmulas.
- Bloques plegables en Markdown (24): solo el razonamiento («Pensar») se pliega; los `<details>` de las respuestas se
  muestran como texto.
- Corrección del dictado con IA (26): mandaría el dictado a un modelo; queda para cuando haya un botón explícito.
- Voces de proveedor (27): solo la voz del sistema; las de proveedor mandarían el texto fuera.
- Generación de imágenes y audio/vídeo por modelo (28): ningún modelo local de Arka lo hace y la API no se ha conectado a eso.
- Mini apps HTML en la pantalla de inicio (29): ejecutar JavaScript en un WebView con lo que escribe un modelo es un riesgo.
- Calendario, contactos, fotos y portapapeles como herramientas (30): ya llegan por las apps de la familia por IPC;
  no se duplican en Arka.
- Ubicación (31): Arka no pide permiso de ubicación; el clima lo resuelve la app Clima.
- Notificaciones como herramienta del modelo (34): un modelo no debe avisar en nombre de la persona; solo las tareas.
- Datos del dispositivo como herramienta (37): el benchmark los muestra a la persona; no se dan a un modelo.
- Gráficas de uso y saldo (41): hoy tokens por chat (exactos en el teléfono, estimados en la API); sin saldo ni gráficas.
- Widgets (42) y ventanas flotantes (43): fuera del alcance de 1.0 (hay accesos directos y mosaicos).
- Copias a destinos remotos (44): Arka no sube datos de la persona a servidores; la copia local por archivo ya está.
- Proxies, DNS, Tailscale y Shizuku (45, 39): dan permisos de sistema o abren red hacia el teléfono.
- El agente cambia ajustes (46): lo que configura la persona solo lo cambia la persona (ARQUITECTURA, regla 6).
- Enlaces internos `arka://` (47) y manual consultable por el agente (48): las intenciones de Lucía abren las páginas;
  un esquema público abriría Arka desde cualquier app.
- Idioma (49): Arka es solo en español.
- Primer uso guiado (50): pendiente; hoy el chat explica qué falta (modelo o API).
- Vista de registros y reintentos para compartir (51): hay registro de errores en Seguridad; compartirlo queda pendiente.
- Tareas programadas con el modelo del teléfono (16): hoy solo las responde la API (cargar el modelo desde un trabajo en
  segundo plano necesita más memoria y tiempo del que Android da).
- Servidores MCP de la persona en el chat Modelo (11): hoy solo en el chat API.

## Pendiente de 1.1.0

- `/v1/chat/completions` en el Worker de ejemplo: hoy no la tiene, así que no sirve como «Salida a internet».
- Grabaciones largas con Cohere: no da marcas de tiempo; siguen con Whisper.
- Apagar la pantalla y hacer capturas por voz: necesitaban el servicio de accesibilidad, que se quitó por seguridad.

## No se hará (de PocketPal, prioridad C)

- Cuentas, compras, Plus y PalsHub: Arka no tiene cuentas ni cobra.
- Enviar opiniones o resultados del benchmark: nada sale del teléfono sin que la persona lo configure.
- Reglas remotas de dispositivos: dependen de un servidor de PocketPal.
- Búsqueda web y leer URLs como herramienta: la IA no puede pedir URLs (regla de la familia).
- Servidor de API local: abriría un puerto en el teléfono.
- Catálogo de «pals» (B): depende de su servicio; el prompt de sistema por modelo cubre lo mismo en local.
