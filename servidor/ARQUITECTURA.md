# Arquitectura de Arka Servidor

```text
app/src/main/java/com/zirakusa/
├── telefonoservidor/    Tramas y CodigoDeEmparejar: el protocolo. Copia exacta de la de Arka (lo mira una prueba)
└── arkaservidor/
    ├── red/             Escucha (el puerto), Tls, Identidad, Emparejados, Puerta, Freno, Turnos, RedLocal;
    │                    Puente (un modelo entre dos teléfonos);
    │                    GrupoDirecto (qué hacer con Wi-Fi Direct), P2p (lo que hace Android) y Cofre
    ├── motor/           Motor (JNI) y Peticion (la lista cerrada de lo que llega al motor)
    ├── modelo/          Catálogo, descarga y archivo elegido
    ├── ui/              La pantalla y el QR
    ├── Servidor.kt      Encender y apagar: une todo lo anterior
    ├── Servicio.kt      El aviso fijo con «Apagar»
    └── Vigia.kt         Batería y temperatura
app/src/main/cpp/        llama.cpp (sin copiar), solo la plantilla, las herramientas y el muestreo; reparto.cpp, su RPC sin puerto
```

El cliente está en Arka: `arka2/android/arka/.../telefonoservidor/cliente`. Se compila también aquí, sin copiarlo: con él
habla el principal de un modelo repartido con su ayudante, y las pruebas con este servidor.

## El puerto

Existe solo entre «Encender» y «Apagar» (`Escucha`). Se ata a la dirección privada de la Wi-Fi o de la
red directa, nunca a todas; quien no es de la misma subred se cierra antes del cifrado. Si esa red cambia o cae, se apaga. El servicio no se vuelve a crear solo.

TLS 1.3 de Android; 1.2, con ECDHE y AEAD, si uno de los dos Android no tiene 1.3. La clave (EC P-256) y su certificado los
crea el Keystore y la clave no sale de él. Arka compara el SHA-256 del certificado durante el saludo: si no es, no manda nada.

## Directo, sin router

`GrupoDirecto` crea un grupo de Wi-Fi Direct con este teléfono como dueño, y `P2p` es lo único que habla con Android: en las
pruebas es de mentira.

- **Nombre y clave**: desde Android 10 los pone la app, al azar (la clave, 192 bits); en el 8 y el 9, el sistema. Son los
  mismos en cada encendido, cerrados con una clave del Keystore. Si fueran nuevos cada vez, Arka tendría que escanear cada
  vez, y a cambio no se ganaría nada: entrar en la red no deja usar el servidor. Se renuevan al quitar un teléfono.
- **La seguridad no se apoya en esa clave.** TLS 1.3, huella, código de un uso y token son los mismos en los dos modos.
- **Solo se toca el grupo propio.** Antes de crearlo se apunta su nombre. Si Android mató la app, al abrirla o al encender se
  quita el grupo que lleva ese nombre y del que este teléfono es dueño. Uno ajeno se deja y se dice.
- **Apagar lo quita siempre**, también si se toca mientras Android lo está creando: se espera a que aparezca y se quita.
- **Si se cae**, lo dicen los avisos de Android y una comprobación cada 5 s; se cierra el puerto y se corta lo que haya.

## El protocolo

Va directo sobre TLS y no es HTTP: una página web no puede hablarlo. Una conexión, una petición. Cada trama es tipo (1 byte),
largo (4) y JSON.

| De Arka        |                                                 | Del servidor    |                                                     |
| -------------- | ----------------------------------------------- | --------------- | --------------------------------------------------- |
| 1 `EMPAREJAR`  | versión, código y nombre                        | 16 `ESPERA`     | sigue ahí: al menos cada 4 s                        |
| 2 `ENTRAR`     | versión y token                                 | 17 `EMPAREJADO` | token y nombre                                      |
| 4 `GENERAR`    | mensajes, herramientas y ajustes de generación  | 18 `ESTADO`     | tras entrar: nombre, modelo, contexto, si está libre |
| 5 `PARAR`      | dejar la respuesta; cerrar hace lo mismo        | 19 `TROZO`      | texto, razonamiento o llamada, según salen          |
|                |                                                 | 20 `FIN`        | la respuesta entera y los tiempos                   |
|                |                                                 | 21 `ERROR`      | un motivo de una lista cerrada, nunca texto         |

El QR: `arkaservidor:1?m=w&d=<IPv4 privada>&p=<puerto>&h=<huella>&c=<código>`. En «Directo», `m=d` y además
`&r=<nombre de la red>&k=<clave>`, los dos en Base64 para direcciones. Solo vale un nombre que empiece por `DIRECT-` y una clave
WPA2 (de 8 a 63 signos ASCII): un QR no puede meter el teléfono en otra Wi-Fi. Arka 2.3.0-a1 reconoce `m=d` y dice que hace
falta una versión más nueva; `m=w` no ha cambiado, así que las a1 siguen funcionando en la Wi-Fi de casa.

**Emparejar.** El código tiene 128 bits, dura dos minutos y se gasta al usarlo, se deje entrar o no. Tras tocar «Dejar
entrar», el teléfono recibe un token de 256 bits; aquí se guarda solo su SHA-256 y se compara en tiempo constante. Caben ocho
teléfonos. Quitar uno corta lo que tenga abierto. Escanear otra vez a un servidor ya conocido solo cambia su dirección o
su modo: si la huella es la misma y el token vale, no hay que tocar nada aquí.

## Un modelo entre dos teléfonos (1.1.0-a1, de prueba)

El **principal** es el servidor de siempre: tiene el archivo y contesta a Arka. El **ayudante** presta memoria y procesador, con el
mismo puerto, cifrado, código y «Dejar entrar». Le llegan números y no texto, pero no es un secreto para él: con las capas en la
mano se puede deducir parte de lo escrito.

**Quién entra.** El código del ayudante empieza por `arkaayudante:`: Arka 2.3 dice que no es de Arka Servidor, y el principal
rechaza uno de `arkaservidor:`. Emparejar un principal lleva `para: "repartir"`; cada papel rechaza lo del otro, y tienen listas de
emparejados distintas.

| Del principal   |                                       | Del ayudante |                                               |
| --------------- | ------------------------------------- | ------------ | --------------------------------------------- |
| 6 `REPARTIR`    | versión del RPC y commit de llama.cpp | 18 `ESTADO`  | tras entrar: que es ayudante y cuánto presta  |
| 7 `DATOS`       | bytes del RPC, hasta 64 KB            | 22 `LISTO`   | desde aquí, `DATOS` en los dos sentidos       |
| 8 `PULSO`       | cada 4 s: las medidas                 | 23 `ECO`     | contesta al pulso con su temperatura          |

Sin nada en 30 s, la conexión se corta. `Tramas.VERSION` no cambia: Arka no usa estas tramas.

**El motor.** `reparto.cpp` incluye `ggml-rpc.cpp` sin modificarlo y pone, en lugar de su transporte, dos tubos en memoria de 1 MB;
`Puente` los une a la conexión TLS. No hay puerto, ni descriptor que otra app pueda abrir.

- **Reparto por capas:** al ayudante van las últimas, la mitad o las que hagan falta para que el resto quepa aquí, sin pasar de lo que
  presta (la mitad de su memoria). La entrada y la salida se quedan en el principal.
- **Corte:** donde ggml cerraría la app, se marca el enlace como roto. Se mira al cargar y tras cada paso, y sale `AYUDANTE`; a Arka
  le llega «el modelo falló». Tras un corte el modelo se suelta y se vuelve a abrir entero.
- **Lo que llega al ayudante** pasa antes por una lista cerrada de órdenes con topes, y la memoria se cuenta al pedirla.
- **Lo guardado:** ggml ofrece guardar los trozos de más de 10 MB. Van a `noBackupFilesDir`, con su hash por nombre, escritos aparte y
  renombrados al acabar; al leer se comprueba el hash. Tope: lo que presta, y siempre 500 MB libres.

**Riesgo conocido:** un principal al que se dejó entrar y con mala intención podría mandar un cálculo que cierre la app del ayudante.
El código RPC de llama.cpp es experimental.

## Límites

| Qué                          | Tope                                                                       |
| ---------------------------- | -------------------------------------------------------------------------- |
| Conexiones                   | 24; sin token, 8 en total y 3 por dirección                                |
| Antes de saber quién es      | 1 KB y 10 s para todo, saludo incluido                                     |
| Petición                     | 1 MB, 60 s, 32 niveles de JSON, 256 mensajes, 32 herramientas              |
| Generaciones                 | Una, y dos esperando; al resto se le dice que está ocupado                 |
| Quien no lee                 | A los 20 s parado o con 2 MB sin entregar, se corta                        |
| Quien falla                  | Desde el quinto fallo, su dirección espera 1 s, que se dobla hasta 5 min   |

Lo que no está en la lista de `Peticion` no llega al motor: ni gramáticas, ni plantillas, ni rutas.

## El motor

llama.cpp `e922afc6eaafefa3aafe1ef5a806643171b46841` (MIT) por JNI, sin su servidor HTTP ni sus descargas. Tres variantes de
CPU (ARMv8.0, 8.2 y 8.6); al arrancar se usa la mejor que entienda el teléfono. Contexto de 4.096, u 8.192 si sobra memoria.
Reaprovecha el principio de la conversación anterior si es el mismo y del mismo teléfono; al preguntar
otro, se olvida. Solo texto.

**Calor y batería** (`Vigia`): a 42 °C va más despacio y a 46 °C, o si Android avisa de calor grave, se para y lo dice. Por
debajo del 15 % sin cargar, también se para.

## Permisos

| Permiso                                                 | Para qué                                                    |
| ------------------------------------------------------- | ----------------------------------------------------------- |
| `INTERNET`, `ACCESS_NETWORK_STATE`                      | El puerto en la Wi-Fi y descargar el modelo que pides       |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`  | Seguir encendido con el aviso fijo                          |
| `POST_NOTIFICATIONS`                                    | Ese aviso. Se pide al tocar «Encender»                      |
| `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`                | Crear y quitar la red directa, y saber si la Wi-Fi está encendida. No se preguntan |
| `NEARBY_WIFI_DEVICES`, con `neverForLocation`           | Lo exige `createGroup` desde Android 13. Se pide al tocar «Encender» en «Directo» |
| `ACCESS_FINE_LOCATION`, solo hasta Android 12           | Del 10 al 12 lo exige `createGroup` y no hay otro. Se pide igual. No se lee la ubicación |
| `ACCESS_COARSE_LOCATION`, solo hasta Android 12         | Android 12 no pregunta por la exacta si no se pide también esta |
| `WAKE_LOCK`                                             | Que no se duerma a media respuesta                          |

En la Wi-Fi de casa no se pide ninguno de los de la red directa. En Android 8 y 9 `createGroup` no exige permiso que preguntar.

Desde fuera solo se puede abrir la pantalla. La biblioteca de AndroidX añade un receptor que solo puede llamar el sistema
(`DUMP`). Sin copias de seguridad.

## Sin herramienta MCP, a propósito

Otra app no debe poder encender un puerto ni decidir quién entra. Tampoco Arka: se enciende con la mano en este teléfono.

## Sin probar en un teléfono

Todo lo de repartir un modelo entre dos, y LFM2.5 8B. La clave del Keystore dentro del TLS de Android, la Wi-Fi real, Wi-Fi Direct entero (qué hace cada fabricante, si convive con
la Wi-Fi de casa, la dirección que da al grupo), la velocidad, y si cada fabricante deja el servicio vivo con la
pantalla apagada. Las pruebas usan Conscrypt, el TLS de Android, en el ordenador.
