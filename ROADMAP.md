# Arka: lo que falta y lo que no se hará

Solo lo pendiente; lo hecho está en `CHANGELOG.md`.

## Pendiente

- Tareas programadas con el modelo del teléfono (hoy solo las responde la API: cargar el modelo desde un trabajo en
  segundo plano necesita más memoria y tiempo del que Android da a un trabajo).
- Servidores MCP de la persona también en el chat Modelo (hoy solo en el chat API).
- Capas en GPU para el modelo del teléfono (la build de llama.cpp es solo CPU).

## No se hará (de PocketPal)

- Cuentas, compras y suscripciones: Arka no tiene cuentas ni cobra.
- Enviar opiniones o resultados del benchmark: nada sale del teléfono sin que la persona lo configure.
- Reglas remotas de dispositivos: dependen de un servidor de PocketPal.
- Búsqueda web: la IA no puede pedir URLs (regla de la familia).
- Servidor de API local: abriría un puerto en el teléfono.
- Catálogo de «pals»: depende del servicio de PocketPal; el prompt de sistema por modelo cubre lo mismo en local.

## No se hará (fase 2)

- Terminal Linux / sandbox (PRoot, BusyBox): licencias GPL y cientos de MB; además ejecutaría código.
- Navegador controlado por la IA: choca con la regla «nada de fetch a URLs que mande la IA».
- Mini apps HTML en la pantalla de inicio: ejecutar JavaScript en un WebView con lo que escribe un modelo es un riesgo.
- Subagentes: más llamadas y más superficie sin una necesidad clara en el teléfono.
- Destinos de copia remotos: Arka no sube datos de la persona a servidores.
- Shizuku y Tailscale: dan permisos de sistema o abren red hacia el teléfono; fuera del modelo de seguridad de Arka.
