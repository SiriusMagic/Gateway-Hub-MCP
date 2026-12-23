# Reconocimiento de intenciones y diagnóstico MCP

## Luna y Stone

La entrada escrita y la transcripción final usan el mismo intérprete. «Pon New Americana al 50 %» se convierte en
una sola llamada local a Stone. El volumen viaja como número y Stone lo aplica antes de reproducir. La petición
no usa internet ni consulta al modelo de conversación.

```json
{
  "jsonrpc": "2.0",
  "id": "7ff7419e-069c-4450-be51-305779a066f4",
  "method": "tools/call",
  "params": {
    "name": "player_play_by_title",
    "arguments": { "titulo": "New Americana", "volumen": 50 }
  }
}
```

Stone admite `titulo` de hasta 200 caracteres, `volumen` entre 0 y 100, `ecualizador` y `segundoPlano` como
booleanos e `idPista` para elegir una coincidencia. El resultado incluye el estado, los pasos, la pista confirmada
o las coincidencias disponibles. Luna ofrece «opción 1», «opción 2», etc. cuando el título es ambiguo. Si Stone
no responde en cinco segundos o no confirma el inicio, Luna muestra «Resultado sin confirmar». La reproducción
puede haberse iniciado. Luna no repite esa llamada automáticamente.

## Comprobar una conexión

1. En la app de destino, abre **Ajustes › Modo MCP**. Para una prueba local, activa **Permitir MCP local** en
   la app y en **Arka › MCP › General**. Android comprueba que ambas APK estén firmadas por el mismo desarrollador.
2. Abre **Arka › MCP › Diagnóstico MCP**, elige la app y pulsa **MCP local**. La prueba llama a
   `player_state` en Stone y a `ping` en las otras apps.

Desde Arka 1.1.0 no hay prueba «Por Hub» ni «Redireccionar a Hub»: las apps solo responden a Arka dentro del teléfono.
Tampoco hay informes automáticos: el diagnóstico no sale del teléfono.

El diagnóstico de Luna muestra por separado la última transcripción, la última intención con sus argumentos cuando usa la herramienta de Stone,
el resultado de MCP y los fallos recientes. El detalle con texto está disponible en la sesión. Se conserva
el último fallo con metadatos y se le puede adjuntar un comentario privado en el teléfono.

## Dictado

El transcriptor recibe audio PCM a través de `UtteranceTranscriber`. Los modelos se bajan desde Ajustes de
voz, con revisión fijada y verificación SHA-256. Sin modelo descargado, Mocos pide descargar uno (ya no hay reconocedor dentro del APK).

| Opción | Variante | Tamaño |
| --- | --- | ---: |
| Cohere Transcribe nano (beta) | dos archivos Q8_0 | 473 022 432 bytes |
| Whisper Turbo Q5 (predeterminada) | large-v3-turbo Q5_0 | 574 041 195 bytes |
| Whisper Turbo Q8 | large-v3-turbo Q8_0 | 874 188 075 bytes |
| Whisper Large-v3 Q5 | large-v3 Q5_0 | 1 081 140 203 bytes |

Para comprobar títulos en tu teléfono, prueba «Pon New Americana al cincuenta por ciento», «Reproduce Alone»
y «Reproduce Esta cobardía». Compara el título transcrito y el que llegó en `titulo`, y revisa el tiempo en
**Diagnóstico MCP**.

En **Configuración › Modelos y Voz › Gestionar modelos**, **Importar modelo (.bin)** copia un archivo elegido en Archivos y
**Añadir desde Hugging Face** lista los de un repositorio público (tamaño y SHA-256 comprobados). La app comprueba el
formato GGML multilingüe y la carga con whisper.cpp antes de ofrecer un modelo propio.

Mantén pulsado un mensaje del chat para copiarlo. Las respuestas también tienen un botón **Copiar respuesta**.
**Guardar chat** exporta una copia en texto UTF-8 mediante el selector de archivos de Android.

Para compilar Arka Prueba, ejecuta `./gradlew :app:assemblePhoneTest` desde `android/`. El APK queda en
`android/app/build/outputs/apk/phoneTest/`. Para actualizar la edición de prueba se requiere su misma firma.

## Ramas de la familia

Todas las ramas de revisión se llaman `codex/mcp-diagnostico` y parten del `main` correspondiente.

| Aplicación | Base de la rama | Referencia de los controles |
| --- | --- | --- |
| [Gateway Hub MCP](https://github.com/SiriusMagic/Gateway-Hub-MCP/tree/codex/mcp-diagnostico) | `9a46dcf` | Dictado de prueba en `86562ea` |
| [Stone](https://github.com/SiriusMagic/Stone/tree/codex/mcp-diagnostico) | `cf2f095` | `081b5c5` |
| [Brújula](https://github.com/SiriusMagic/Br-jula-mcp.../tree/codex/mcp-diagnostico) | `c5c92abf` | `c7f1e0e1` |
| [Cámara](https://github.com/SiriusMagic/C-mara-mcp/tree/codex/mcp-diagnostico) | `68ece458` | `9375b7ea` |
| [Calculadora](https://github.com/SiriusMagic/Calculadora.mcp/tree/codex/mcp-diagnostico) | `f060de6b` | `e563cd0d` |
| [Calendario](https://github.com/SiriusMagic/Calendario-mcp/tree/codex/mcp-diagnostico) | `1d9a5ade` | `1d75c326` |
| [Clima](https://github.com/SiriusMagic/Clima-mcp/tree/codex/mcp-diagnostico) | `d1842b5b` | `a57f844f` |
| [Filem](https://github.com/SiriusMagic/Filem.mcp/tree/codex/mcp-diagnostico) | `bfab6f8b` | `1b93c084` |
| [Luma](https://github.com/SiriusMagic/Galer-a-mcp/tree/codex/mcp-diagnostico) | `8dae3042` | `41732689` |
| [Grabadora](https://github.com/SiriusMagic/Grabadora-mcp/tree/codex/mcp-diagnostico) | `f267c9e3` | `4a32b779` |
| [Inicio](https://github.com/SiriusMagic/Laucher-mcp/tree/codex/mcp-diagnostico) | `60282aae` | `5c3af546` |
| [Nivel](https://github.com/SiriusMagic/Nivel-burbuja-mcp/tree/codex/mcp-diagnostico) | `e2ed6a1f` | `0f498c82` |
| [Notas](https://github.com/SiriusMagic/Notas.mcp/tree/codex/mcp-diagnostico) | `f3f8ae5c` | `3c771469` |
| [QR](https://github.com/SiriusMagic/Qr-mcp/tree/codex/mcp-diagnostico) | `af824d6e` | `37c7f361` |
| [Redes](https://github.com/SiriusMagic/Analizador-de-redes-mcp/tree/codex/mcp-diagnostico) | `7ec887a2` | `d5ee509d` |
| [Reloj](https://github.com/SiriusMagic/Reloj-mcp/tree/codex/mcp-diagnostico) | `f507ef22` | `991b6112` |
| [SMS](https://github.com/SiriusMagic/SMS/tree/codex/mcp-diagnostico) | `943b5611` | `0bb599a7` |
| [Stone Video](https://github.com/SiriusMagic/Stone-v-deo-mcp/tree/codex/mcp-diagnostico) | `1d8ba94a` | `7c55f614` |
| [Teléfono y Contactos](https://github.com/SiriusMagic/Tel-fono.mcp/tree/codex/mcp-diagnostico) | `5a7e4d6f` | `d41132d9` |

Tienda distribuye las APK. Su repositorio carece de proveedor MCP propio. Contactos usa el servicio de Teléfono.
