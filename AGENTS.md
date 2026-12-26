# Arka: reglas para agentes

Tres carpetas: **`arka2/`** (Arka 2, la app del teléfono: React Native y Kotlin), **`servidor/`** (Arka Servidor, otra app:
un teléfono viejo presta su modelo a Arka por la Wi-Fi; reglas en `servidor/AGENTS.md`) y **`worker/`** (un Worker de Cloudflare de
ejemplo y opcional: Arka no lo usa y no se despliega solo). Contrato de la familia: `laucher-mcp/FAMILIA.md` (§3 IPC).

- Para la app, lee `arka2/AGENTS.md` y `arka2/ARQUITECTURA.md`. Para un módulo del Worker, `worker/MODULES.md`. Abre solo lo
  que necesites.
- Pruebas (debe pasar todo; nunca desactives ni saltes una prueba; lint sin avisos nuevos):
  - App: las de «Comprobar» en `arka2/README.md`.
  - Arka Servidor: las de «Compilar y comprobar» en `servidor/README.md`.
  - Worker de ejemplo: `cd worker && npm test`.
- Cada versión de Arka: sube `versionCode` y `versionName` en `arka2/android/app/build.gradle` y `version` en
  `arka2/package.json`, compila, pasa `scripts/analizar-apk.js`, copia el APK a `arka2/android/Arka-<versión>.apk` (borra el
  anterior) y anótalo en `CHANGELOG.md` de la raíz: la Tienda enseña los cuatro primeros puntos en negrita de esa sección,
  unos 160 caracteres en total. El primer párrafo del `README.md` es su descripción en la Tienda.
- Ese APK va como fichero normal de git, **no en LFS** (`.gitattributes`): agotaría el cupo gratis de descargas. GitHub
  rechaza ficheros de 100 MB o más; por eso las bibliotecas y el JavaScript van comprimidos.
- Firma: la de depuración del entorno, igual que el resto de la familia. Nunca entra en git.
- Intenciones: toda herramienta de la familia tiene la suya (`Skill`, `Examples`, `SkillWords`, `SkillEffects` y
  `AllToolsTest`, en `arka2/android/arka`) o su motivo en el mapa: `laucher-mcp/MCP-MAPA.md` (`FAMILIA.md` §13).
- Ninguna app tiene relay ni enlace público, y ninguna abre un puerto salvo Arka Servidor, encendido a mano y solo en la
  Wi-Fi o en su red directa: no lo vuelvas a abrir en otra. Lo que una app deja propuesto nunca se dice
  como hecho.
- Documenta solo lo hecho y probado; lo no probado en un teléfono se dice.
- Cada módulo nuevo del Worker lleva su prueba en `worker/test/`, con al menos: lista de herramientas, una llamada correcta, una
  con argumentos malos y el caso de "no encontrado".
- Prohibido: `eval`, `Function()`, SQL concatenado, HTML sin `esc()`, `fetch` a URLs que mande la IA, y secretos en el
  código o en los registros (logs).
- No publiques el Worker ni cambies `name` en `worker/wrangler.toml`: la nube del propietario solo la toca el propietario.
