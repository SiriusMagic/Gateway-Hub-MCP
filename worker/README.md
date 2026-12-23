# Worker de ejemplo: Gateway Hub MCP (opcional)

Arka **no usa ni necesita** esta carpeta: desde Arka 1.1.0 la app no se conecta a ningún hub. Se conserva como ejemplo
para quien quiera montar su propio Worker de Cloudflare. No hay despliegue automático: solo se publica si lo haces tú.

Qué es: un servidor MCP (`/mcp`) con un enlace por IA, permisos, límites y métricas, y un panel (`/admin`).
**No es la dirección que pide «Salida a internet» de Arka**: esa página necesita un servidor compatible con OpenAI
(`POST /v1/chat/completions`), y este Worker no tiene esa ruta. Puede servir, eso sí, como servidor MCP remoto en
Arka › Servidores MCP (con «Salida a internet» encendida).

| Prefijo | App | Qué hace |
|---|---|---|
| `notes_` | Notas | Crear, buscar, leer, editar y borrar |
| `utils_` | Utilidades | Hora en cualquier zona horaria y números al azar |

## Uso

1. Abre **`https://<hub>/admin`** y pega tu **acceso**: `https://<hub>#hub_…`, o solo el token del
   propietario. Los enlaces antiguos de las apps (`stn_…`) y los de agente (`gw_…`) no sirven para entrar.
2. **Crea un enlace por IA:** pon un nombre, elige las apps, si es solo lectura y cuántos días
   dura. El panel muestra el enlace **una sola vez**: pégalo en Claude o ChatGPT como conector
   personalizado.
3. Arriba del panel ves quién lo usó en los últimos 5 minutos y cuántas llamadas hizo en la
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
- **Cerrar el hub:** con un toque en `/admin`, `/mcp` responde 503 a todos sin mirar el token.
- **Datos:** argumentos validados en el servidor con el esquema de cada herramienta, SQL siempre
  parametrizado, HTML siempre escapado y sin cookies (sin riesgo de CSRF).
- **Red:** el hub no hace ninguna petición a internet (ni a un relay ni a otra web): no puede usarse para llamar a nada.
- **Aislamiento:** un módulo que falla no tumba a los demás.
- **Sin dependencias en ejecución:** MCP, validación y calculadora están escritos a mano; `wrangler`
  solo sirve para publicar.

## Desarrollo

```sh
cd worker
npm ci
npm test                 # 29 pruebas en Node (enrutador, módulos, agentes, cierre, límites, panel)
npm run dev              # http://127.0.0.1:8790 (secretos locales en .dev.vars, ignorado por Git)
openssl rand -base64 32 | npx wrangler secret put HUB_TOKEN   # 32+ caracteres aleatorios
npx wrangler deploy
```

- Añadir una app: [`MODULES.md`](MODULES.md).
- Arquitectura: [`../ARQUITECTURA.md`](../ARQUITECTURA.md).

> El Worker se publica como `stone-hub` para conservar la dirección y los datos actuales. Para
> cambiarle el nombre, edita `name` en `wrangler.toml`; tendrá otra dirección y otro almacenamiento.
