# Arquitectura

```text
gateway-hub-mcp/
├── arka2/                  # Arka 2, la app del teléfono → arka2/ARQUITECTURA.md
│   ├── src/                # Interfaz y motor del chat (React Native, de PocketPal)
│   │   ├── arka/           # Une la interfaz con la parte propia de Arka
│   │   └── net/            # La puerta de red de JavaScript
│   ├── android/arka/       # Kotlin sin interfaz: órdenes, canal con las apps, salida, tareas, migración, vista aislada
│   ├── android/app/        # La aplicación: módulos nativos, puerta de red nativa, entradas del sistema
│   ├── android/Arka-*.apk  # El APK publicado (fichero normal de git, no LFS)
│   ├── patches/            # Cambios a bibliotecas (patch-package)
│   └── scripts/            # Licencias, textos y análisis del APK
├── servidor/               # Arka Servidor, OTRA app: un teléfono viejo presta su modelo por la Wi-Fi → servidor/ARQUITECTURA.md
├── worker/                 # EJEMPLO opcional (Cloudflare Worker, MCP): Arka no lo usa y no se publica solo
│   ├── src/                # Notas y utilidades por MCP, agentes, panel /admin → worker/README.md y worker/MODULES.md
│   └── test/
└── .github/workflows/      # Pruebas del Worker y de Arka 2
```

## Reglas

1. **Una sola puerta de red.** `src/net/` y `red/NetGate.kt` solo dejan leer de Hugging Face, por HTTPS y tras una acción de
   la persona. La salida a internet (`data/InternetExit.kt`) es la única que envía contenido a internet, a la dirección que
   puso la persona y si la encendió. Al teléfono servidor se llega solo por la Wi-Fi de casa o por la red que crea ese teléfono, con la huella y el token de su QR. Nada de direcciones fijas de un proveedor de IA.
2. **Arka no abre ningún puerto.** El único puerto es de Arka Servidor, otra app, mientras la persona lo tiene encendido y
   solo en su Wi-Fi o en la red directa que crea. Las apps de la familia hablan con Arka por un canal firmado (`FAMILIA.md` §3), nunca por un
   puerto, un relay ni el Worker. `scripts/analizar-apk.js` lo busca en el APK compilado.
3. **Lo que se puede abrir desde fuera** está en la lista de `ManifiestoTest`, cada cosa con su permiso de firma o del
   sistema; añadir algo exige cambiar esa prueba y decir quién lo llama.
4. **Sin secretos en el código ni en los registros.** Los de la persona se cifran con el almacén de claves de Android.
5. **Lo que la persona configura, solo lo cambia la persona:** la salida a internet, las claves, la descarga de modelos,
   la memoria y las tareas no tienen herramienta para los modelos. Las órdenes solo abren la página, salvo «recuerda que…»,
   que dice la persona.
6. **Solo el texto de la persona es una orden.** Lo que escribe un modelo, tu Workflow u otra app nunca lo es. Lo que se
   propone y falta por confirmar nunca se dice como hecho.

## El APK

Las bibliotecas nativas y el JavaScript van comprimidos (`useLegacyPackaging`, `enableBundleCompression`): así pesa menos de
100 MB, el máximo de GitHub, y cabe en git sin LFS. A cambio, Android extrae las bibliotecas al instalar y Arka descomprime
el JavaScript en memoria al abrirse. `BibliotecasTest` comprueba que React Native las busca donde Android las dejó.

Arka 1.1.2 (Kotlin y Compose, en `android/`) sigue en el historial, commit `9fe217e`. Arka 2 usa el mismo identificador y la
misma firma; qué pasa con sus datos está en `arka2/ARQUITECTURA.md`.
