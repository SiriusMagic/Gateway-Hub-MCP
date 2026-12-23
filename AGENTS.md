# Arka: reglas para agentes

Dos carpetas: **Arka** (`android/`, la app del teléfono) y **`worker/`** (un Worker de Cloudflare de ejemplo y opcional:
Arka no lo usa y no se despliega solo). Contrato de la familia: `laucher-mcp/FAMILIA.md` (§3 IPC).

- Lee `ARQUITECTURA.md` y, para un módulo del Worker de ejemplo, `worker/MODULES.md`. Abre solo lo que necesites.
- Pruebas (debe pasar todo; nunca desactives ni saltes una prueba; lint sin avisos nuevos):
  - Worker de ejemplo: `cd worker && npm test`.
  - Arka: `cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assemblePreview`.
- Cada versión de Arka: sube `versionCode` y `versionName`, copia el APK a `android/Arka-<versión>.apk` (borra el
  anterior) y anótalo en `CHANGELOG.md` (las novedades esperan en «Sin publicar» hasta entonces).
- Arka habla con las apps solo por IPC nativo firmado (`IpcClient`: `handshake`, HMAC-SHA256, respuesta firmada; `PhoneMcp`).
  Nunca se envía una petición sin firma ni se acepta una respuesta sin ella. Conviven dos canales (`ChannelState`): el estricto
  (`person_only`, SMS 1.0.2: solo la persona lo enciende, en la app) y el anterior; un cambio se prueba con los dos
  (`FamilyChannelTest`, con copias del código real en `src/test/…/family/`: si cambia en SMS, tráelo).
  Lo que una app deja propuesto (`proposed`, `needs_confirmation`, `pending`) nunca se dice como hecho (`ToolStatus`).
  Ninguna app tiene relay, puerto ni enlace público: no lo vuelvas a abrir. `IpcActivity` nunca guarda argumentos ni
  respuestas.
- Red: solo `data/NetGate.kt` abre conexiones. Todo lo que no sea una descarga de Hugging Face pedida por la persona pasa
  por `InternetExit` (apagada de fábrica). Sin direcciones fijas de proveedores de IA. Lo que se escribe en la salida es un
  `ExitBody` (filtrado por `ExitFilter`); un camino nuevo lleva su caso en `ExitRoutesTest`. `data/Secrets.kt` viene de SMS:
  si cambia allí, tráelo.
- Carpeta compartida `Descargas/model/`: modelos (GGUF, Whisper `.bin`, Cohere) y datos de Lucía (`learned_intents.lucia`,
  `intents_dataset.lucia`). Se leen donde están; se escribe con `.part` y renombrar, con respaldo interno. Nunca borres ni
  muevas lo que la persona puso ahí.
- Cada módulo nuevo del Worker lleva su prueba en `worker/test/`, con al menos: lista de herramientas, una llamada correcta, una
  con argumentos malos y el caso de "no encontrado".
- Prohibido: `eval`, `Function()`, SQL concatenado, HTML sin `esc()`, `fetch` a URLs que mande la IA, y secretos en el
  código o en los registros (logs).
- No publiques el Worker ni cambies `name` en `worker/wrangler.toml`: la nube del propietario solo la toca el propietario.
- Firma: la de depuración del entorno, igual que el resto de la familia.
- Intenciones: toda herramienta de la familia tiene la suya (`Skill` + `Examples` + `AllToolsTest`) o su motivo en el
  mapa: `laucher-mcp/MCP-MAPA.md` (`FAMILIA.md` §13; `python3 tools/mcp_map.py --check`).
