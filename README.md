# Arka

Arka es un asistente para teléfonos Android que funciona en el propio aparato. Haz una pregunta y contesta un modelo de
inteligencia artificial que descargas una vez y corre dentro del teléfono; di o escribe una orden («pon una alarma a las
7», «pon música») y la hace al momento, sin internet y sin modelo. También maneja las demás apps de la familia, como
Stone, Notas o Reloj, si se lo permites. No tiene cuentas, anuncios ni estadísticas. En español y en inglés.

## Descarga

[Arka 2.3.10](arka2/android/Arka-2.3.10.apk) (versionCode 117, 91 MB). Android 8 o posterior, **solo teléfonos de 64 bits
(arm64-v8a)**. Se instala encima de 1.1.2: mismo paquete `com.zirakusa.gatewayhub` y misma firma (certificado SHA-256
`63c0404f…f09df986cd`).

[Arka Servidor 1.1.0-a1](servidor/Arka-Servidor-1.1.0-a1.apk), de prueba, (6 MB) es otra app, para un teléfono viejo que ejecuta el modelo para Arka:
[`servidor/README.md`](servidor/README.md).

Antes de actualizar:

- **Ocupa bastante más que 1.1.2:** la descarga pasa de 12 a 91 MB y, ya instalada, son unos 270 MB. Los modelos se
  descargan aparte; cada uno ocupa de cientos de MB a varios GB.
- **No hay vuelta atrás sin desinstalar.** Para regresar a 1.1.2 hay que desinstalar Arka, y eso borra sus datos.
- **Tus chats de 1.1.2 se copian** al historial, y los modelos que Arka 2 entiende se aprovechan sin descargarlos otra vez.
- **No se traen** los servidores MCP añadidos a mano, las habilidades importadas, las frases que aprendió el modelo o se
  ampliaron con IA, ni los ajustes de voz, tono y modelo elegido. Sus ficheros no se borran. La lista completa está en
  [`arka2/ARQUITECTURA.md`](arka2/ARQUITECTURA.md).

El propietario dio el visto bueno para publicarla. Cambios: [`CHANGELOG.md`](CHANGELOG.md).

## Qué hace

- **Chat con un modelo del teléfono** (GGUF, con llama.cpp), con compañeros (Pals), modo de voz e historial.
- **Órdenes por voz o texto, en español:** música, notas, tareas, alarmas, llamadas, mensajes, fotos, archivos, cálculo,
  clima, obra, brújula y más. Lo que borra o cambia algo importante pregunta antes. La interfaz y las respuestas están en
  español e inglés; las órdenes se dan en español.
- **Asistente del teléfono (opcional):** si la eliges en los ajustes de Android, el gesto del asistente abre un panel de voz
  desde abajo. Con el teléfono bloqueado no hace nada; llamar, escribir a alguien o borrar se confirma tocando «Sí».
- **Revisar una app:** dice en palabras qué puede hacer una app instalada o un APK, sin abrirla ni instalarla, y qué apps
  tienen ahora la Accesibilidad, las notificaciones o la administración del teléfono. No dice si es un virus.
- **Código:** pides una página web y el modelo del teléfono escribe sus archivos, sin internet. Se ve funcionando y aislada,
  con los cambios línea a línea; nada se guarda solo y cada petición se puede deshacer. Abre y guarda ZIP.
- **Voz sin conexión:** Whisper o Cohere Transcribe, que se descargan desde la app y se comprueban.
- **Tu Workflow (opcional, apagado de fábrica):** un servidor tuyo compatible con OpenAI, por `https`, para el chat y las
  tareas programadas.

```text
Arka (teléfono) ──canal firmado──▶ Stone · Notas · Reloj · Teléfono · SMS…   (dentro del teléfono, sin puertos)
      ├── Hugging Face ──https──▶ solo al buscar o descargar un modelo
      └── «Salida a internet» (apagada de fábrica) ──https──▶ tu Workflow
```

## Seguridad

- **Sin puertos.** Arka no abre ninguno.
- **Una sola puerta de red**, solo `https`. Con la salida a internet apagada, ningún chat sale del teléfono.
- **Las apps de la familia** hablan con Arka por un canal que comprueba la firma en cada llamada.
- **Las claves** se cifran con el almacén de Android. Antes de enviar algo a tu Workflow se tapan los códigos, claves y
  tarjetas que Arka reconoce; va por patrones y alguno puede pasar.

Más en [`arka2/PRIVACIDAD.md`](arka2/PRIVACIDAD.md) y [`arka2/PERMISOS.md`](arka2/PERMISOS.md).

## Carpetas

- **`servidor/`**: Arka Servidor, otra app, de prueba: un teléfono viejo presta su modelo a Arka por la Wi-Fi.
  [`servidor/README.md`](servidor/README.md).
- **`arka2/`**: Arka 2, la app. Cómo compilarla y probarla: [`arka2/README.md`](arka2/README.md).
- **`worker/`**: un Worker de Cloudflare **de ejemplo y opcional**. Arka no lo usa ni lo necesita, y no se publica solo.

El código y el APK de Arka 1.1.2 ya no están en el árbol: siguen en el historial, en `android/` del commit `9fe217e`
(`git checkout 9fe217e -- android`).

Arquitectura: [`ARQUITECTURA.md`](ARQUITECTURA.md). Pendiente y descartado: [`ROADMAP.md`](ROADMAP.md).

Arka 2 parte de [PocketPal AI](https://github.com/a-ghorbani/pocketpal-ai) 1.25.1 (MIT, Copyright (c) 2024 Asghar
Ghorbani; licencia en [`arka2/LICENSE-POCKETPAL`](arka2/LICENSE-POCKETPAL)). Las demás licencias se leen en Acerca de ›
Licencias.
