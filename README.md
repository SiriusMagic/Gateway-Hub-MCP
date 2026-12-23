# Gateway Hub MCP

**Un solo enlace MCP para que una IA (Claude, ChatGPT, Codex…) use varias apps**, en lugar de
conectarlas una por una. Cada herramienta lleva el prefijo de su app, y el enrutador
(`src/router.ts`) envía cada llamada a la app que le corresponde.

| Prefijo | App | Qué hace |
|---|---|---|
| `notes_` | Notas | Crear, buscar, leer, editar y borrar |
| `utils_` | Utilidades | Hora en cualquier zona horaria y números al azar |

**El hub nunca llega al teléfono.** Las apps de la familia (Stone, Luma, Calculadora, Teléfono, SMS…) ya no tienen relay
ni enlace público: solo responden a Arka en el propio teléfono, por IPC firmado (`FAMILIA.md` §3). Un ataque a la
dirección pública del hub no puede alcanzar ninguna app.

```text
Claude / ChatGPT ──https──▶ Gateway Hub (Cloudflare Worker, TypeScript)
   (un enlace por agente)     │ enlace del agente → apps permitidas · lectura/escritura · caducidad
                              │ 120/min · 1 MiB · validación de argumentos · métricas
                              ▼
                          router.ts ── prefijo ──▶ notes_ · utils_   (dentro del hub; sin salida a internet)

Arka (teléfono) ──IPC firmado──▶ Stone · Luma · Calculadora · Teléfono · SMS…   (nunca por el hub)
```

## Quién hace qué

| | Gateway Hub (este repo) | Arka y cada app (en el teléfono) |
|---|---|---|
| Enlaces para las IA | ✅ Uno por agente, con apps permitidas, solo lectura y caducidad | Sin enlaces: solo Arka, por IPC firmado |
| Quién está conectado | ✅ «Conectados ahora» (últimos 5 min, también el token del propietario) | Historial de accesos de cada app |
| Apagar | Pausar o revocar un enlace, **pausar todos** o **cerrar el hub** | ✅ **Interruptor en cada app** (o todas a la vez desde Arka) |
| Métricas | ✅ Llamadas, errores y latencia por agente, app y herramienta | Las suyas, locales |

## App Android

La app del teléfono se llama **Arka** (antes Gateway Hub): el hub y **Mocos**, el asistente (antes Lucía/Luna), en **una sola app** con un solo
icono. [Descarga Arka 1.0.1](android/Arka-1.0.1.apk): se instala encima de la versión anterior (mismo paquete
`com.zirakusa.gatewayhub`; misma firma que 0.13.2, comprobada con `apksigner`: certificado SHA-256 `63c0404f…f09df986cd`). Ya no hay «Lucía Prueba» aparte. Consulta las
instrucciones en [Arka para Android](android/README.md).

**Qué hace (1.0.1, versionCode 78):**

- **Órdenes por voz o texto, en español,** para las apps de la familia instaladas: música, notas, tareas, alarmas, llamadas,
  mensajes, fotos, archivos, calculadora, clima y más. Las reglas funcionan sin internet; lo que borra o cambia algo
  importante pregunta antes.
- **Chat con un modelo del teléfono** (llama.cpp) o con una API que tú configures, con adjuntos, memoria, tareas y benchmark.
- **MCP:** las herramientas de cada app en el propio teléfono, con interruptor; y el panel de este hub.
- **Nuevo en 1.0.1, con Herramientas 1.1.0** (antes Nivel):
  - Doblado EMT: «dobla un tubo de media: 12 pulgadas abajo, 30 a la derecha y 14 arriba» responde con el corte y cada
    marca, o con el motivo si no se puede. Comprueba siempre la toma en tu dobladora.
  - Obra: «¿cuántos sacos para una losa de 4 por 3 metros y 10 centímetros?», caída de tensión, escaleras, pintura…
  - Un cuarto por sus paredes, la lista de materiales, los proyectos y los tubos guardados.
- **Nuevo en 1.0.1, con Brújula 1.1.0:** «¿qué me falta para alinearlo?», «¿cuánto he girado?», «¿cuántas vueltas llevo?».

Lo nuevo de 1.0.1 está probado con pruebas automáticas, **no en un teléfono real**. Si la app es más antigua, Arka pide
actualizarla. Todos los cambios: [`CHANGELOG.md`](CHANGELOG.md).

El diseño de Arka 1.0 está adaptado de [PocketPal AI](https://github.com/a-ghorbani/pocketpal-ai) (MIT, Copyright (c)
2024 Asghar Ghorbani; licencia completa en `android/app/src/main/assets/licenses/PocketPal.txt`). Tipografías Inter,
Fraunces y JetBrains Mono bajo SIL OFL 1.1 (licencias en la misma carpeta; todas se leen en Configuración › Acerca de). Lo que queda fuera, con su motivo: `ROADMAP.md`.

## Uso (desde el teléfono, sin pegar tokens en ningún chat)

1. Abre **`https://<hub>/admin`** (o la app) y pega tu **acceso**: `https://<hub>#hub_…`, o solo el token del
   propietario. Los enlaces antiguos de las apps (`stn_…`) y los de agente (`gw_…`) no sirven para entrar.
2. **Crea un enlace por IA:** pon un nombre, elige las apps, si es solo lectura y cuántos días
   dura. El panel muestra el enlace **una sola vez**: pégalo en Claude o ChatGPT como conector
   personalizado.
3. En **Conectados** (Arka) o arriba del panel ves quién lo usó en los últimos 5 minutos y cuántas llamadas hizo en la
   última hora. Puedes **pausar o revocar** cada enlace, **pausar todos** y **cerrar el hub**: cerrado, no responde a
   nadie, ni siquiera al token del propietario, hasta que lo abras. Si el token del propietario se filtró, cierra el hub y
   cámbialo: `openssl rand -base64 32 | npx wrangler secret put HUB_TOKEN`.
4. Las **métricas** de 24 h y 7 días siguen en su pestaña.

## Seguridad

- **Transporte:** solo HTTPS (una petición por HTTP se rechaza, no se redirige). Cabeceras HSTS,
  nosniff, no-store, DENY y CSP sin scripts en `/admin`.
- **Token del propietario:** secreto de Cloudflare (`wrangler secret put HUB_TOKEN`), de 32 caracteres aleatorios o
  más: con uno débil el hub no abre. Solo él abre
  el panel; los enlaces de agente nunca lo abren.
- **Enlaces de agente:** `gw_` + 256 bits aleatorios. Se muestran una vez y solo se guarda su
  SHA-256.
- **Permisos:** un agente solo **ve y llama** las herramientas de sus apps. En solo lectura, solo las
  que leen (`readOnlyHint`).
- **Límites:** 120 peticiones por minuto por cliente; 600 por minuto entre todos los clientes en `/mcp` y `/admin`
  (contra ataques desde muchas direcciones; la API del propietario queda fuera para poder cerrar el hub en pleno ataque);
  tras 20 tokens erróneos, bloqueo de un minuto; cuerpo de 1 MiB como máximo; lotes de 20.
- **Cerrar el hub:** con un toque en Arka (o en `/admin`), `/mcp` responde 503 a todos sin mirar el token.
- **Datos:** argumentos validados en el servidor con el esquema de cada herramienta, SQL siempre
  parametrizado, HTML siempre escapado y sin cookies (sin riesgo de CSRF).
- **Red:** el hub no hace ninguna petición a internet (ni a un relay ni a otra web): no puede usarse para llamar a nada.
- **Aislamiento:** un módulo que falla no tumba a los demás.
- **Sin dependencias en ejecución:** MCP, validación y calculadora están escritos a mano; `wrangler`
  solo sirve para publicar.

## Desarrollo

```sh
npm ci
npm test                 # 29 pruebas en Node (enrutador, módulos, agentes, cierre, límites, panel)
npm run dev              # http://127.0.0.1:8790 (secretos locales en .dev.vars, ignorado por Git)
openssl rand -base64 32 | npx wrangler secret put HUB_TOKEN   # 32+ caracteres aleatorios
npx wrangler deploy
```

- Añadir una app: [`MODULES.md`](MODULES.md).
- Arquitectura: [`ARQUITECTURA.md`](ARQUITECTURA.md).

> El Worker se publica como `stone-hub` para conservar la dirección y los datos actuales. Para
> cambiarle el nombre, edita `name` en `wrangler.toml`; tendrá otra dirección y otro almacenamiento.
