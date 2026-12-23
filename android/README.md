# Arka para Android

App nativa (Kotlin, Jetpack Compose). El icono abre el **Chat**; desde el menú lateral, Modelos, Benchmark, Memoria,
Tareas programadas, Habilidades, Servidores MCP y Configuración. No hay que iniciar sesión en ningún sitio.

- **Asistente:** voz o texto en español, entendido en el teléfono, para las apps de la familia. Llamar, escribir o borrar
  pide confirmación. Se abre con su icono, el mosaico de ajustes rápidos o los accesos directos.
- **Voz sin internet:** en Configuración › Modelos y Voz eliges y descargas el modelo (Cohere Transcribe nano o Whisper). Sin
  modelo, Arka pide descargar uno. **Modo conteo** («vamos a contar»): cuenta lo que dices y lo guarda como tabla en Notas.
- **Chat Modelo:** un modelo del teléfono. En **Modelos** descarga **Qwen3.5 2B** (1,28 GB, el recomendado) o, con poca
  RAM, **Qwen3.5 0.8B** (0,53 GB); también Qwen3 4B y Qwen2.5 1.5B. Se comprueba el SHA-256 antes de activarlo.
- **MCP:** las apps solo responden a Arka en el teléfono, por IPC firmado (`content://<app>.hublink`, `FAMILIA.md` §3).
  Aquí se ve y se apaga su conexión, y se enciende en las apps que lo permiten; las más nuevas (SMS 1.0.2) solo se encienden
  dentro de la app, por unos días.
- **Puertos y accesos:** los puertos abiertos de este teléfono. Solo cuenta los que responden dos veces; Android no
  permite saber de qué app es uno desconocido.

## Salida a internet (opcional)

Configuración › **Salida a internet** (o «abre la salida a internet»). Apagada de fábrica.

1. Escribe la dirección `https` de tu Worker, compatible con OpenAI (`/v1/chat/completions`), y el nombre del modelo.
2. Si pide clave, escríbela: queda cifrada en el teléfono y solo viaja a esa dirección. Si cambias de servidor, se borra.
3. Enciende «Permitir la salida» y toca **Probar**.

Encendida, funcionan el chat API, las tareas programadas, «Ampliar con IA» y los servidores MCP que añadas. Apagada,
ninguno sale, tampoco en segundo plano. La orden de voz solo abre la página: ni la voz ni un modelo pueden encenderla.

La compilación requiere Android SDK 36, NDK 29.0.13113456 y CMake 3.31.6. CMake descarga una revisión fija de [llama.cpp](https://github.com/ggml-org/llama.cpp) para la variante ARM64.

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

- **Red:** una sola puerta (`data/NetGate.kt`), solo HTTPS. Las descargas de Hugging Face salen solo cuando las tocas.
- **Credenciales:** cifradas con AES-GCM y el **Android Keystore**. 1.1.0 borra todas las de versiones anteriores al
  arrancar, antes de usar la red, y apaga los servidores MCP y las tareas. «Borrar todas las credenciales» lo repite cuando
  quieras. **Borrarlas aquí no las revoca:** hazlo en cada proveedor.
- **Lo que no se ofrece a la salida:** SMS, notificaciones, llamadas, contactos y Walkie-Talkie. En lo demás se tapan los
  códigos, claves, tarjetas y cuentas que se reconocen (por patrones: `data/ExitFilter.kt`, `data/Secrets.kt`).
- **Sin puertos, sin servicio de accesibilidad y sin rol de asistente.** Otra app solo puede compartir texto y archivos.
- Sin copias de seguridad de Android (`allowBackup=false` y reglas de extracción que lo excluyen todo). La copia por archivo
  de Arka no guarda claves.
- Visibilidad de paquetes limitada (`<queries>`), sin `QUERY_ALL_PACKAGES`.

## Compilar y probar

```sh
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assemblePreview
# Sin acceso a GitHub (llama.cpp no se puede descargar): usa una copia del mismo commit
./gradlew -PllamaSourceDir=/ruta/a/llama.cpp -PwhisperSourceDir=/ruta/a/whisper.cpp :app:assemblePreview
```

- Las capturas de cada pantalla quedan en `app/build/screenshots/`.
- El APK instalable sale en `app/build/outputs/apk/preview/app-preview.apk`. Usa la misma
  configuración que Stone (AGP 8.13.2, Kotlin 2.3.21, para que R8 entienda los metadatos), está
  firmado con la clave de depuración de la máquina.
  Ya no hay variante «Lucía Prueba» para instalar en paralelo: todo va en Arka.
