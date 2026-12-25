# Arka: lo que falta y lo que no se hará

Solo lo pendiente; lo hecho está en `CHANGELOG.md`.

## Siguiente

- **Arka Servidor:** hecha la primera entrega (1.0.0-a1 y Arka 2.3.0-a1, Wi-Fi de casa), sin probar entre dos teléfonos. Falta
  Wi-Fi Direct, para usarlo sin una Wi-Fi común.
- **Revisar una app:** no mira el JavaScript compilado ni las bibliotecas nativas por dentro.
- **Código:** devolver los cambios a la carpeta importada, `import` entre archivos de JavaScript y pasar de una página a otra
  tocando un enlace.

## Pendiente de 2.0

- Medir en teléfonos la velocidad y la memoria de Cohere Transcribe.
- Prestar el modelo a Notas y Grabadora con Arka cerrada: hoy solo con Arka abierta.
- Órdenes en inglés: la interfaz y las respuestas ya están en los dos idiomas; las órdenes, solo en español.
- `dns-prefetch` y `preconnect` en la vista previa de páginas: se comprobó que la página no puede crearlos, pero no se
  pudieron medir en Chromium de escritorio.
- Una guía para montar un Workflow propio: el Worker de ejemplo no tiene `/v1/chat/completions`, así que no sirve para eso.

## Lo que 1.1.2 tenía y 2.0 no trae

- Servidores MCP añadidos a mano y su uso en el chat.
- Habilidades importadas.
- Frases que aprendió el modelo o ampliadas con IA. Las que enseña la persona sí siguen.
- Carpeta compartida de modelos: ahora se añaden desde Modelos.

## No se hará

- Cuentas, compras y servicios de pago: Arka no tiene cuentas ni cobra.
- Enviar opiniones, errores o resultados de rendimiento: nada sale sin que la persona lo configure.
- Servidor de API en el teléfono: abriría un puerto.
- Que un modelo pida direcciones de internet por su cuenta o cambie los ajustes de la persona.
- Cliente MCP por STDIO: ejecutaría programas en el teléfono.
- Servicio de accesibilidad, para apagar la pantalla o hacer capturas por voz: se quitó por seguridad.
