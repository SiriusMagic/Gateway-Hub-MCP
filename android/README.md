# Arka (Gateway Hub) para Android

App nativa (Kotlin, Jetpack Compose) del **propietario** del Gateway Hub. Hace lo mismo que el panel
web `/admin`, pero en el teléfono:

- **Conectados (primera pestaña):** quién usó el hub en los últimos 5 minutos (también el token del propietario) y
  cuántas llamadas hizo en la última hora; «Pausar» cada uno, «Pausar todos los enlaces» y **«Cerrar el hub»**:
  cerrado, no responde a ninguna IA, ni con el token del propietario, hasta que lo abras.
- **Agentes:** crear un enlace por IA (apps permitidas, solo lectura, duración), copiarlo una sola
  vez, y pausar, reanudar o revocar.
- **Acceso en un solo pegado:** `https://<hub>#hub_…` o solo el token. Si pegas un enlace antiguo de
  una app o de un agente, la app explica qué es.
- **Conexión IPC de la familia (MCP):** las apps no tienen relay ni enlace público; solo responden a Arka en el teléfono
  por IPC firmado (`content://<app>.hublink`, `FAMILIA.md` §3). Aquí se enciende o apaga su «Conexión IPC con Gateway
  Hub» (todas o una a una), se **permite en local** (Mocos y sus reglas usan las herramientas sin internet) y se **crean
  los tokens** de cada IA (Agentes del hub, que nunca llegan al teléfono).
- **Lucía (asistente dentro de Arka; mantén pulsado el icono › «Lucía»):** voz o texto en español, entendido en el teléfono, para abrir apps de la familia,
  reproducir música y recomendaciones en Stone, alarmas y temporizadores, llamar y escribir (con confirmación), clima,
  agenda y «buenos días». Muestra su «cerebro» en nodos que se encienden con cada orden. Ver `assistant/`.
  La voz se reconoce **sin internet** con el modelo Whisper que elijas en Ajustes › Modelos (sin modelo, pide
  descargar uno). Se abre con su icono, con el gesto de la esquina o el botón de encendido si es el asistente del teléfono.
  **Modo conteo** («vamos a contar»): cuenta lo que dices en voz alta y lo guarda como tabla en Notas (carpeta Conteos).
- **Métricas:** llamadas, errores y tiempo de respuesta en 24 h y 7 días, por agente, por app y por
  herramienta.

## Conversación local en Lucía

Al abrir Gateway Hub aparece el **Chat**. Desde el menú lateral abre **Modelos**, **MCP** o **Ajustes**.

1. En **Modelos**, descarga **Qwen3.5 2B** (1,28 GB, el recomendado) o, si el teléfono tiene poca RAM,
   **Qwen3.5 0.8B** (0,53 GB). Siguen disponibles **Qwen3 4B** (2,50 GB) y **Qwen2.5 1.5B** (1,12 GB). Qwen3.5 es
   Apache-2.0 (`assets/licenses/Qwen3.5.txt`). En un teléfono ARM64, Lucía comprueba el SHA-256 antes de activar el modelo. Instala una voz en español sin conexión desde
   **Ajustes** si quieres oír las respuestas.
2. En **MCP** puedes revisar las apps instaladas sin una sesión del Hub. Activa **Permitir MCP local**. Con Stone
   abierto previamente y el modelo seleccionado, prueba «¿qué canciones de Daft Punk hay en Stone?» o «¿qué está
   sonando?». Puedes hacerlo en modo avión.
3. En **MCP › Crear token**, usa el acceso de propietario para entrar a **Agentes**, elegir
   permisos y copiar el enlace del agente. Para que Lucía consulte un Hub remoto, pega un enlace de agente
   en **Configuración › Reconocimiento de intenciones y Harness** y usa una petición como «busca mis notas de viaje en el Hub». Los cambios en
   el Hub requieren confirmación en pantalla.


La compilación de la rama experimental requiere Android SDK 36, NDK 29.0.13113456 y CMake 3.31.6. CMake descarga una revisión fija de [llama.cpp](https://github.com/ggml-org/llama.cpp) para la variante ARM64.

## Arka 1.0

- **Diseño** adaptado de PocketPal AI (MIT, Copyright (c) 2024 Asghar Ghorbani; `assets/licenses/PocketPal.txt`), con
  Inter, Fraunces y JetBrains Mono (OFL). Apariencia en Configuración › General.
- **Chat Modelo:** ⋮ › «Ajustes del modelo» (temperatura, top-p/k, min-p, repetición, tokens, contexto, hilos, semilla,
  prompt de sistema, Pensar), razonamiento plegable, tok/s y TTFT bajo cada respuesta, imágenes con un `mmproj-*.gguf`
  en `Descargas/model/`.
- **Menú lateral:** Chat, Modelos, Benchmark (local, no se sube), Memoria, Tareas programadas, Habilidades y Servidores MCP.
- **Compartir › Preguntar a Arka** desde cualquier app (texto, imágenes, archivos de texto).
- Lo que no está y por qué: `ROADMAP.md` en la raíz.

## Seguridad

- Habla solo con la API del propietario (`/api/admin/*`), **solo por HTTPS** (`network_security_config`
  sin excepciones). Las direcciones `http://`, con usuario o con ruta se rechazan.
- El **token del propietario** se guarda cifrado con AES-GCM y una clave del **Android Keystore**, y
  viaja solo en la cabecera `Authorization`, nunca en la URL. No se guarda hasta que el hub lo acepta.
  Si el hub lo rechaza más tarde, la sesión se cierra sola.
- Sin copias de seguridad (`allowBackup=false` y reglas de extracción vacías): el token no sale del
  teléfono.
- `FLAG_SECURE`: no se pueden hacer capturas y no aparece la vista previa en Recientes.
- Los enlaces nuevos se muestran **una vez** y no se guardan. Al copiarlos se marcan como sensibles,
  así que Android 13+ no los muestra en la vista previa del portapapeles.
- Único permiso: `INTERNET`. Para el escáner, la visibilidad de paquetes se limita a las apps que
  declaran `com.zirakusa.gatewayhub.action.APP` (`<queries>`), sin `QUERY_ALL_PACKAGES`.

## Compilar y probar

```sh
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assemblePreview
# Sin acceso a GitHub (llama.cpp no se puede descargar): usa una copia del mismo commit
./gradlew -PllamaSourceDir=/ruta/a/llama.cpp :app:assemblePreview
# Prueba real opcional contra un hub: crea un agente de prueba y lo revoca al terminar
GATEWAY_HUB_URL=https://… GATEWAY_HUB_TOKEN=… ./gradlew :app:testDebugUnitTest --tests '*LiveHubTest'
```

- Las capturas de cada pantalla quedan en `app/build/screenshots/`.
- El APK instalable sale en `app/build/outputs/apk/preview/app-preview.apk`. Usa la misma
  configuración que Stone (AGP 8.13.2, Kotlin 2.3.21, para que R8 entienda los metadatos), está
  firmado con la clave de depuración de la máquina.
  Ya no hay variante «Lucía Prueba» para instalar en paralelo: todo va en Arka.
