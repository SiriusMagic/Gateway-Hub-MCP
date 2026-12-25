# Arka: lo que falta y lo que no se hará

Solo lo pendiente; lo hecho está en `CHANGELOG.md`.

## Siguiente

- **Asistente del teléfono:** hecho en 2.0.1-a2, de prueba. Falta probarlo en un teléfono y publicarlo.
- **Arka 2.1, Código:** un agente que escribe páginas y archivos dentro de un proyecto, con vista previa. Empezado, sin
  publicar.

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
