# Arquitectura de Arka 2

## Partes

| Dónde           | Qué                                                                         |
| --------------- | --------------------------------------------------------------------------- |
| `src/`          | La interfaz y el motor del chat (React Native, de PocketPal)                |
| `src/arka/`     | Une la interfaz con la parte propia de Arka                                 |
| `src/net/`      | La puerta de red de JavaScript                                              |
| `android/arka/` | Kotlin sin interfaz: órdenes, canal con las apps, salida, tareas, migración |
| `android/app/`  | La aplicación: módulos nativos, puerta de red nativa, entradas del sistema  |

`android/arka` conserva el paquete de 1.1.2 (`com.zirakusa.gatewayhub`) para que
sus pruebas entren sin editar. La aplicación usa el mismo identificador y la
misma firma que 1.1.2.

## Un mensaje en el chat

1. La persona escribe o habla. `src/arka/ordenes.ts` pregunta a Arka si es una
   orden (3 segundos como mucho; si no contesta, no lo es).
2. Si lo es, Arka la hace y contesta. No interviene ningún modelo.
3. Si no lo es, contesta el modelo elegido: uno del teléfono, el del teléfono
   servidor o tu Workflow.

Lo que lleva `soloModelo` se salta el paso 1: lo compartido desde otra app, lo
que la persona marcó como «no era una orden» y los mensajes copiados de 1.1.2.

## El asistente del teléfono

`android/arka/.../asistente/` tiene el panel y sus reglas; `android/app/.../asistente/`,
lo que Android ata. No usa React Native, así que se abre sin esperarlo.

- **Quién lo abre** (`QuienAbre`). `Activity.showAssist` deja a cualquier app pedir
  el asistente con datos. Android lo marca: a esas no se les enseña, y los datos no
  se leen nunca. Si no se sabe quién fue, se ve, pero el micrófono espera a un toque.
- **Bloqueo** (`Panel`, `Guardia`). Se mira al abrir, al escuchar, antes de cada
  orden y de cada «sí», y antes de enseñar algo. Cada apertura es un turno: lo que
  llega de uno anterior se tira.
- **Confirmar** (`ReglaDelPanel`). Lo que no está en la lista de inofensivo pide un
  toque; una herramienta nueva, también. Hablar con una pregunta abierta la olvida.
- **Voz** (`OidoDelTelefono`, `voz/`). El modelo que se eligió para dictar, con su
  propia copia de Whisper (`arka_whisper.cpp`, sobre las fuentes de whisper.rn) o
  Cohere. Se suelta de la memoria a los 30 segundos de cerrar.
- **Modelo.** Solo el de este teléfono y solo si está cargado (`MotorDeArka.pide`).
- **`SinDictado`.** Android no acepta un asistente sin reconocedor de voz, y mientras
  Arka lo sea lo usa para las apps que piden el del teléfono. Contesta que no, sin
  micrófono: esas apps pueden decir que el dictado no está disponible.

No hay herramienta para abrirlo ni ponerlo a escuchar desde otra app: sería justo
lo que se quiere impedir.

## Código

Un agente que escribe páginas web dentro de un proyecto. Tres partes:

- **El almacén** (`:arka`, `codigo/`). Un proyecto es un índice (`proyecto.json`:
  nombre → huella) y sus contenidos, guardados por su huella en `objetos/`. El
  nombre que escribe el modelo nunca es una ruta del teléfono. Lo guardado, el
  borrador y los puntos de retorno son índices: cambiar uno es sustituir un
  fichero, entero o nada. `Taller` lo lleva a la interfaz, en un solo hilo.
- **El agente** (`src/arka/codigo/agente.ts`). El corredor de PocketPal con cuatro
  herramientas: leer, escribir, cambiar un trozo y borrar. No tiene red, órdenes de
  Arka ni otras apps.
  - Trabaja sobre el borrador. Lo guardado solo lo cambia la persona, viendo antes
    qué cambia. Borrar pregunta por el nombre, y lo borra la respuesta.
  - El resultado sale de comparar los archivos (`cambiados`), no de lo que dice el
    modelo. Un cambio que no cambia nada se le devuelve como error.
  - Hace un repaso contra lo pedido y, si él mismo dice que falta algo, una vuelta
    más. Para a las 8 vueltas o al tercer error igual.
  - Lo que lee en un archivo, y los errores de la página, son datos.
- **La pantalla** (`src/screens/CodigoScreen/`). La página se junta en un solo
  documento (`Pagina.kt`), que sabe de qué archivo sale cada línea, y se ve en
  `VistaAislada`. Allí `localStorage` es de mentira y no se guarda.

El modelo es el del chat, prestado como a Notas: si la persona escribe en el chat,
el agente se para. Necesita 8.192 de contexto. Puede ser el del teléfono servidor, si
llega a ese contexto. Nunca usa tu Workflow.

**Sin herramienta MCP, a propósito.** Pedirlo desde fuera sería dejar que otra app
escribiera programas y los viera correr en Arka, y el trabajo dura minutos con la
persona mirando. Sí hay órdenes: «abre Código» y «hazme una página web que…», que
la abre con el texto puesto y sin enviar. En el panel del asistente solo se ofrece
ir a Arka.

No hace: devolver los cambios a la carpeta importada (sale un ZIP), módulos de
JavaScript entre archivos (`import`), ni pasar de página tocando un enlace.

## Teléfono servidor

Otro teléfono de la persona, con la app Arka Servidor (`servidor/`), ejecuta el modelo y
Arka lo usa por la Wi-Fi de casa o por una red que crea ese teléfono. **Arka solo llama; el puerto es de la otra app.** El
protocolo, sus límites y sus ataques están en `servidor/ARQUITECTURA.md`.

- **`telefonoservidor/`** (`:arka`): el protocolo y el cliente, sin Android. `Tramas` y
  `CodigoDeEmparejar` son la misma copia que en el servidor, y una prueba las compara.
- **`servidor/TelefonoServidor`**: guarda a quién llamar. El token está cerrado en el
  Keystore y JavaScript no puede pedirlo, ni la huella ni la dirección. Llama siempre por
  la red Wi-Fi que toca, aunque haya datos o VPN, y solo a una dirección privada. Durante el saludo
  compara la huella del certificado con la del QR; si no es, no envía nada.
- **`servidor/RedDelServidor`**: las dos redes. `Redes` es lo que hace Android; `Enlaces`
  decide cuándo pedir la directa y cuándo soltarla.
- **`src/arka/servidor.ts`**: un motor más de `completionEngines`, y «Modelo de <nombre>»
  en el selector. El QR se lee en `:app` (`LectorDeQr`, cámara y ZXing), sin pasar por
  JavaScript, y su pantalla no se puede capturar.
- **Cambiar de modelo lo hace la persona.** Si el otro no contesta, se dice y se ofrece el
  de aquí; no se cambia solo ni se va a internet. Cada respuesta del otro teléfono lo
  lleva escrito.
- **Lo que contesta es texto no fiable**, como lo de cualquier modelo: no llega a las
  órdenes, y las herramientas las ejecuta Arka con sus preguntas.

Quién lo usa: el chat y Código. No lo usan el panel del asistente, las tareas ni las apps
que piden prestado el modelo (Notas, Grabadora): esas piden «el de este teléfono».

No se tapan códigos ni claves como al salir a internet: es un teléfono de la persona, lo
aceptó con un toque en cada uno, y tapar trozos rompería los archivos de Código.

**Sin herramienta MCP, a propósito.** Otra app podría decidir a qué teléfono va el chat.
Hay órdenes: «usa el teléfono servidor», «deja de usar el teléfono servidor» y «abre
teléfono servidor». Usar y dejar solo valen dichas dentro de Arka; en el panel del
asistente se ofrece ir a Arka, y desde otra app no hacen nada.

### Directo, sin router

El otro teléfono crea una red de Wi-Fi Direct y su QR trae el nombre y la clave. Arka la
pide con `WifiNetworkSpecifier` (Android 10 o posterior): es una red solo para Arka y sin
internet, y las conexiones van por ese `Network`. Android le pregunta a la persona.

- **Se pide al usarla y se suelta siempre**: a los dos minutos de la última respuesta, al
  elegir otro modelo, al olvidar el teléfono, si no se logra entrar y al cerrar la interfaz.
- **La clave de la red** está cerrada en el Keystore, junto al token. No llega a
  JavaScript, a un registro ni a un error.
- **Si no se entra o se pierde**, se corta en el acto y se dice. No se prueba por la Wi-Fi
  de casa ni se cambia de modelo.
- **Un solo modo guardado.** Para pasar de uno a otro se escanea el QR; si la huella es la
  misma y el token vale, no hay que emparejar otra vez.
- **Android 8 y 9** no tienen esa función: solo la Wi-Fi de casa, y se dice.

El resto del teléfono no usa esa red. Pero si su Wi-Fi no puede estar en dos redes a la
vez, Android deja la de casa mientras tanto e internet va por los datos.

## Revisar una app

Qué puede hacer una app instalada o un APK. Solo mira: no abre, no ejecuta, no cambia,
no instala y no descompila. Tres partes:

- **Los lectores** (`:arka`, `revisar/`), propios y sin Android: ZIP, manifiesto,
  recursos (solo para el nombre y los valores por número), DEX (nombres de clase) y
  firmas. El APK es hostil:
  - Los tamaños que dice el archivo no mandan. Cada lector tiene un `Gasto` de tiempo y
    de letras copiadas, así que miles de índices al mismo texto o una bomba acaban
    igual. Lo que no cabe o está roto se apunta en `faltan`, se dice, y lo demás se
    enseña.
  - Lee como Android, no como las herramientas: los atributos por su número y no por su
    nombre, un método de compresión desconocido como «sin comprimir». Así un truco para
    despistar no esconde nada, y además se avisa.
  - `Rastro` busca direcciones y claves en una pasada, sin expresiones regulares. De
    las direcciones quita usuario, contraseña y lo que va tras «?»; de las claves solo
    cuenta cuántas hay.
- **El juicio** (`Poderes`, `Informe`): reglas de permiso o componente a frase. Dice
  «puede», nunca «es».
- **`Revisor`** lo une con Android. El archivo elegido se copia a la memoria temporal y
  se borra al acabar. Android dice si la firma es buena y si es la de la instalada;
  sin eso no se afirma. Lo que él vea y los lectores no, se añade.

**Apps instaladas.** Las que Android deja ver con el `<queries>` de MAIN/LAUNCHER que ya
estaba, más las de la familia. Una sin icono no sale en la lista, pero sí en «Quién
manda ahora» si está activa: esos ajustes los puede leer cualquier app.

**Sin modelo, a propósito.** Se probó a preguntarle sobre el informe con Qwen3.5 2B:
contestaba «no, no es un virus», y «no» a «¿lee mis códigos?» cuando el informe decía que
sí. Las frases las escribe Arka, y a «¿es segura?» contesta un texto fijo.

**Sin herramienta MCP, a propósito.** Enseñaría a otra app qué hay instalado y quién
tiene la Accesibilidad, que es lo que le gustaría saber a quien quiere atacar. Hay
órdenes, que solo abren la pantalla: «analiza un apk», «abre Rea», «qué puede hacer la
app X». En el panel del asistente solo se ofrece ir a Arka.

No mira: el código, el JavaScript ya compilado (Hermes), las bibliotecas nativas por
dentro ni lo que la app descargue después.

## Red

- Ningún puerto abierto. El teléfono servidor escucha en su app, no en esta.
- Dos puertas, una en `src/net/` y otra en `android/app/.../red/`, dejan leer
  solo de Hugging Face y sus servidores de descarga, por HTTPS, y solo tras una
  acción de la persona. La nativa comprueba cada redirección. En la compilación
  de desarrollo no se instala, porque Metro la necesita abierta.
- La salida a internet (`data/InternetExit.kt`) es la única que envía contenido a
  internet: a la dirección que puso la persona, si la encendió.
- El teléfono servidor (`telefonoservidor/cliente`) es la única otra salida, y no
  va a internet: por la Wi-Fi o la red directa, a la dirección privada y a la huella del QR.
  `ExitRoutesTest` y `guardia.test.ts` fallan si aparece otra.
- La vista previa de páginas HTML es propia (`:arka`, `vista/`). La CSP no cubre
  ni los formularios POST en Android ni WebRTC ni `dns-prefetch`, así que va en
  capas: la página en un marco `sandbox` sin origen; CSP en los dos documentos;
  `antes.js`, que corre antes que la página y quita WebRTC y la forma de crear
  `<link>` y marcos; y un WebView que contesta vacío a todo, con un proxy que no
  lleva a ningún sitio. Si el WebView es antiguo, sin JavaScript y con aviso. Una
  página nueva debe usar `VistaAislada`, nunca otro WebView
- El Markdown no carga imágenes remotas
  (`patches/`).
- Los servidores remotos de PocketPal siguen en el código, sin entrada en la
  interfaz y cerrados por la puerta.

## Cohere Transcribe

El llama.cpp de llama.rn no conoce este modelo (`cohere_asr_v2`), así que `:arka`
compila otro, fijado por commit y suma: `src/main/cpp`, `libarka_cohere.so`,
unos 6 MB. Solo exporta tres funciones y no usa red. `NativeCohere` y `Cohere`
(`voz/`) lo llaman; `src/services/asr/engines/cohere` le da la forma de un contexto
de Whisper, y el motor de voz trata los dos igual. Con un idioma que no es, el
modelo se repite sin fin: se detecta, se prueba sin idioma y, si sigue, se parte
el trozo.

La primera compilación descarga el código de llama.cpp de GitHub (40 MB).

## Otras apps

| Entrada             | Quién puede                | Qué hace                                           |
| ------------------- | -------------------------- | -------------------------------------------------- |
| `CompartirActivity` | Cualquier app              | Rellena la caja de un chat nuevo. No envía         |
| `HablarTile`        | El sistema                 | Abre Arka escuchando                               |
| `TextProvider`      | La familia (`ACT` y firma) | Textos para Notas: reglas o el modelo del teléfono |
| `TranscribeService` | La familia (`ACT` y firma) | Transcribe para Grabadora                          |

El motor lo lleva la interfaz, así que otra app solo lo recibe si Arka está
abierta y contesta en 1,5 segundos. Si no, se le dice que no en el acto. Falta
comprobar en un teléfono si se puede con Arka cerrada: ese cambio iría solo en
`MotorDeArka.pide`.

## El modelo en memoria

Al salir de Arka, el modelo sigue cargado 5 minutos: «Mantener el modelo unos
minutos al salir», encendido de fábrica. Apagado, se suelta al salir. En los dos
casos se carga otra vez al volver. Se suelta antes si Android avisa de poca memoria. El reloj es de Android
(`motor/SoltarLuego.kt`), sin servicio ni permiso: si Android congela o cierra
Arka, puede no llegar a tiempo; cerrada, ya no ocupa memoria.

## Idiomas

La interfaz elige (`uiStore.language`, `idiomaDe`) y se lo dice a Kotlin
(`Idioma.poner`), que lo guarda: una tarea, una transcripción o una descarga
escriben con la interfaz cerrada. Las respuestas llevan los dos textos juntos,
`t("español", "inglés")`; los avisos usan `Idioma.textos(contexto)`, no los del
teléfono. `values/` es inglés y `values-es/` español. `SkillWords.kt` tiene en
inglés las preguntas y los nombres de cada orden.

Las órdenes se entienden solo en español. Los textos para Notas siguen el
idioma que pide Notas.

## Lo que deja Arka 1.1.2

`android/arka/.../migracion/`, `src/arka/chatsAntiguos.ts` y
`src/arka/migracion.ts`.

**Chats.** Se copian una vez, antes de leer el historial. Cada uno entra entero
en una sola escritura, con un identificador fijo: tras un corte se sigue sin
repetir ninguno. De un fichero dañado se salva lo que se entienda. `chats.json`
solo se borra desde De tu Arka anterior, con confirmación y con la copia
terminada: `Migracion.borrarChats` se niega antes.

**Modelos.** Uno a uno:

1. Se comprueba: tamaño, cabecera GGUF y, si se conoce, SHA-256.
2. Se apunta adónde va y se mueve (mover no necesita espacio libre).
3. Se añade a la lista de Arka 2. Si el motor no lo abre, vuelve a su sitio.
4. Cuando la lista ya está guardada, se da por traído.

Un corte entre dos pasos se retoma al abrir Arka. Lo que no sirve se enseña en
Ajustes › Arka › De tu Arka anterior, con lo que ocupa. Solo se borra si la
persona lo toca y lo confirma.

| Dato de 1.1.2                                                 | Dónde                                                              | En Arka 2                                                                                                                                          |
| ------------------------------------------------------------- | ------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| Chats                                                         | `chats.json`                                                       | Copiados al historial. El original se queda hasta que la persona lo borra                                                                          |
| Modelos de chat                                               | `lucia-models/*.gguf`, `hugging-face/`                             | Movidos a `models/local/`                                                                                                                          |
| Whisper Turbo Q5, Small Q8 y Cohere (sus dos ficheros)        | `lucia-models/voice/`                                              | Movidos a `asr/`                                                                                                                                   |
| Whisper Turbo Q8 y Large, otros de voz                        | `lucia-models/voice/`                                              | Se quedan; se enseñan y se pueden borrar                                                                                                           |
| Descargas a medias                                            | `lucia-models/**/*.part`                                           | Igual                                                                                                                                              |
| Modelos enlazados                                             | preferencia `linked_models`                                        | Siguen en su carpeta; se nombran. Hay que añadirlos otra vez                                                                                       |
| Carpeta compartida                                            | preferencia `model_folder`                                         | No se usa ni se toca                                                                                                                               |
| Memoria y tareas                                              | `memory.json`, `tasks.json`                                        | Se usan los mismos ficheros                                                                                                                        |
| Frases enseñadas                                              | `learned_intents.lucia`                                            | Se usa el mismo fichero                                                                                                                            |
| Frases que aprendió el modelo                                 | `lucia-intenciones.json`                                           | No se usa. El fichero se queda                                                                                                                     |
| Frases ampliadas con IA                                       | `intents_dataset.lucia`                                            | No se usa. El fichero se queda                                                                                                                     |
| Transcripciones pendientes                                    | `transcribe/queue.json`                                            | Se siguen al abrir Arka                                                                                                                            |
| Servidores MCP                                                | `mcp_servers.json`                                                 | Se conserva la lista, sin claves. No se usa                                                                                                        |
| Habilidades importadas                                        | `skills.json`                                                      | No se usa. El fichero se queda                                                                                                                     |
| Permitir MCP local                                            | preferencia `local_mcp`                                            | Se respeta                                                                                                                                         |
| Salida a internet                                             | preferencia `exit`                                                 | Se usa la misma, encendida o apagada como estaba. Una dirección de la red local ya no vale. Al venir de antes de 1.1.0, las credenciales se borran |
| Accesos y registro de textos                                  | preferencias `ipc_activity`, `text_log`                            | Se siguen usando                                                                                                                                   |
| Cierres                                                       | `crashes.txt`                                                      | Se enseñan en Seguridad                                                                                                                            |
| Tono, modelo y voz elegidos, espera al hablar y demás ajustes | preferencias `assistant`, `generation`                             | No se usan. Se eligen de nuevo                                                                                                                     |
| Fallos y mediciones                                           | `rellenado-*.json`, `lucia-no-reconocidas.json`, `benchmarks.json` | No se usan. Los ficheros se quedan                                                                                                                 |

Volver a 1.1.2 exige desinstalar, y eso borra los datos.
