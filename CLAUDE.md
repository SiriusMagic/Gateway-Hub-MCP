# Gateway Hub MCP: reglas para agentes

Dos partes: **Arka** (`android/`, la app del teléfono y única puerta de la familia hacia fuera) y el **hub** (`src/`, el
Worker de Cloudflare: enlaces de las IA para sus propias apps, `notes_` y `utils_`; nunca llega al teléfono). Contrato común: `laucher-mcp/FAMILIA.md` (§3 IPC).

- Lee `ARQUITECTURA.md` y, para crear un módulo del hub, `MODULES.md`. Abre solo los archivos que necesites.
- Pruebas (debe pasar todo; nunca desactives ni saltes una prueba; lint sin avisos nuevos):
  - Hub: `npm test`.
  - Arka: `cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assemblePreview`.
- Cada versión de Arka: sube `versionCode` y `versionName`, copia el APK a `android/Arka-<versión>.apk` (borra el
  anterior) y anótalo en `CHANGELOG.md` (las novedades esperan en «Sin publicar» hasta entonces).
- Arka habla con las apps solo por IPC nativo firmado (`IpcClient`: `handshake`, HMAC-SHA256, respuesta firmada; `PhoneMcp`).
  Ninguna app tiene ya relay, puerto ni enlace público, y el hub nunca llega al teléfono: no lo vuelvas a abrir. `IpcActivity` nunca guarda argumentos ni respuestas.
- Carpeta compartida `Descargas/model/`: modelos (GGUF, Whisper `.bin`) y datos de Lucía (`learned_intents.lucia`,
  `intents_dataset.lucia`). Se leen donde están; se escribe con `.part` y renombrar, con respaldo interno. Nunca borres ni
  muevas lo que la persona puso ahí.
- Cada módulo nuevo del hub lleva su prueba en `test/`, con al menos: lista de herramientas, una llamada correcta, una
  con argumentos malos y el caso de "no encontrado".
- Prohibido: `eval`, `Function()`, SQL concatenado, HTML sin `esc()`, `fetch` a URLs que mande la IA, y secretos en el
  código o en los registros (logs).
- Publicar el hub: `npx wrangler deploy`. El token del propietario se cambia con `npx wrangler secret put HUB_TOKEN`.
- No cambies `name` en `wrangler.toml` sin avisar: cambia la dirección pública y el almacenamiento.
- Firma: la de depuración del entorno, igual que el resto de la familia.
- Intenciones: toda herramienta de la familia tiene la suya (`Skill` + `Examples` + `AllToolsTest`) o su motivo en el
  mapa: `laucher-mcp/MCP-MAPA.md` (`FAMILIA.md` §13; `python3 tools/mcp_map.py --check`).
