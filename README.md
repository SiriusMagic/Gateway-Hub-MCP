# Arka

Asistente en español para el teléfono Android: entiende voz y texto **en el propio aparato** y maneja las apps de la
familia (Stone, Luma, Notas, Teléfono, SMS, Reloj…). Este repositorio tiene dos carpetas:

- **`android/`**: Arka, la app.
- **`worker/`**: un Worker de Cloudflare **de ejemplo y opcional**. Arka no lo usa ni lo necesita, y no se publica solo.

```text
Arka (teléfono) ──IPC firmado──▶ Stone · Luma · Notas · Teléfono · SMS…     (dentro del teléfono, sin puertos)
      │
      ├── «Salida a internet» (apagada de fábrica) ──https──▶ tu propio Worker y tus servidores MCP
      └── Hugging Face ──https──▶ solo cuando tocas buscar o descargar un modelo
```

## Descarga

[Arka 1.1.2](android/Arka-1.1.2.apk) (versionCode 81). Se instala encima de la anterior: mismo paquete
`com.zirakusa.gatewayhub` y misma firma (certificado SHA-256 `63c0404f…f09df986cd`, comprobada con `apksigner`).
Probada con pruebas automáticas, **no probado en un teléfono real**. Cambios: [`CHANGELOG.md`](CHANGELOG.md).

> **Al abrir 1.1.0 se borran todas las credenciales guardadas en Arka.** Borrarlas del teléfono **no las anula**: si
> alguien las copió, siguen sirviendo hasta que las revoques en cada proveedor (el token de tu hub y sus enlaces de
> agente, las claves de las API de IA y las de cada servidor MCP).

## Qué hace

- **Órdenes por voz o texto, en español,** para las apps de la familia instaladas: música, notas, tareas, alarmas, llamadas,
  mensajes, fotos, archivos, calculadora, clima, doblado EMT, obra, brújula y más. Las reglas funcionan sin internet; lo
  que borra o cambia algo importante pregunta antes.
- **Voz sin conexión:** Cohere Transcribe nano (beta) o Whisper, descargados desde la app y comprobados.
- **Chat con un modelo del teléfono** (llama.cpp), con adjuntos, memoria y benchmark.
- **Salida a internet (opcional):** la dirección `https` de tu propio Worker compatible con OpenAI
  (`/v1/chat/completions`), una clave opcional y el nombre del modelo. Encendida, funcionan el chat API, las tareas
  programadas y tus servidores MCP.
- **MCP en el teléfono:** las herramientas de cada app, con interruptor, por IPC firmado. Las apps con el canal nuevo (SMS
  1.0.2) solo las enciendes tú, dentro de cada una y por unos días; Arka dice hasta cuándo y te lleva a la pantalla.

## Seguridad

- **Sin puertos:** Arka no abre ninguno; una prueba falla si el código de producción lo intenta.
- **Una sola puerta de red** (`data/NetGate.kt`): solo `https`. Con la salida apagada no sale ni una petición, tampoco en
  segundo plano. La salida no sigue redirecciones; las descargas, solo dentro de `huggingface.co` y `hf.co`.
- **Claves:** cifradas con el Android Keystore, nunca en registros, copias ni direcciones, y solo viajan al servidor para
  el que se escribieron. **«Borrar todas las credenciales»** está en Configuración.
- **Dinero y personas:** los SMS, las notificaciones, las llamadas, los contactos y Walkie-Talkie no se ofrecen a la salida. En
  todo lo demás que sale se tapan los códigos, claves, tarjetas y cuentas que Arka reconoce; es por patrones y alguno puede
  pasar (límites en [`CHANGELOG.md`](CHANGELOG.md)).
- **Desde otras apps** solo se puede compartir texto y archivos, que quedan en la caja sin enviarse. Arka no usa servicios
  de accesibilidad ni es el asistente del teléfono.

## Desarrollo

- App: [`android/README.md`](android/README.md) · Arquitectura: [`ARQUITECTURA.md`](ARQUITECTURA.md) · Pendiente y
  descartado: [`ROADMAP.md`](ROADMAP.md).
- Worker de ejemplo: [`worker/README.md`](worker/README.md) (`cd worker && npm ci && npm test`).

El diseño está adaptado de [PocketPal AI](https://github.com/a-ghorbani/pocketpal-ai) (MIT, Copyright (c) 2024 Asghar
Ghorbani; licencia completa en `android/app/src/main/assets/licenses/PocketPal.txt`). Tipografías Inter, Fraunces y
JetBrains Mono bajo SIL OFL 1.1 (en la misma carpeta; todas se leen en Configuración › Acerca de).
