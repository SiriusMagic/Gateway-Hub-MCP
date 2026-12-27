# Arka Servidor

Un teléfono viejo ejecuta el modelo y Arka, en otro teléfono, lo usa por la Wi-Fi de casa o por una red
que crea el viejo, sin router. Versión [1.1.0-a1](Arka-Servidor-1.1.0-a1.apk) (versionCode 4), de prueba. `com.zirakusa.arkaservidor`, Android 8 o posterior, solo teléfonos de 64 bits (arm64-v8a).
Necesita Arka 2.3 en el otro teléfono; para ir sin router, Android 10 o posterior.

Arka no abre ningún puerto. El que escucha es esta app, y solo mientras la enciendes.

## Cómo se usa

1. En el teléfono viejo: elige un modelo (se descarga de Hugging Face o se toma de un archivo) y toca **Encender**.
   Antes puedes elegir cómo se conecta Arka (abajo).
2. Toca **Emparejar un teléfono**: sale un QR que vale una vez y dos minutos. También se puede copiar el código.
3. En Arka: Ajustes › Teléfono servidor, y escanea o pega.
4. En el teléfono viejo aparece «¿Dejar entrar a…?». Toca que sí.

Desde entonces, en el selector de modelos de Arka sale «Modelo de <nombre>». Mientras contesta el otro teléfono, el chat lo
dice.

| Modelo       | Descarga | Pensado para               |
| ------------ | -------- | -------------------------- |
| Qwen3.5 0.8B | 0,5 GB   | Teléfonos con poca memoria |
| Qwen3.5 2B   | 1,3 GB   | Más despacio, mejor        |
| Qwen3.5 4B   | 2,7 GB   | Teléfonos con 6 GB o más   |

En la versión de prueba 1.1.0-a1 hay además **LFM2.5 8B** (5,2 GB), un modelo de expertos. Suele necesitar un teléfono con mucha
memoria o dos (abajo). Su licencia es gratis; para uso comercial, solo por debajo de 10 millones de USD de ingresos al año. En las
pruebas pensaba, y en inglés, aunque se le pidiera que no.

## Los dos modos

| Modo                    | Qué hace falta                                                                                    |
| ----------------------- | ------------------------------------------------------------------------------------------------- |
| **Wi-Fi de casa**       | Los dos teléfonos en la misma Wi-Fi. Es el de fábrica                                              |
| **Directo, sin router** | Este teléfono crea una red de Wi-Fi Direct, sin internet. Los dos cerca; el de Arka, Android 10 o más |

En «Directo»:

- Hay que tener la Wi-Fi encendida, aunque no esté conectada. Android no deja que la encienda una app.
- Al tocar «Encender», Android 13 o posterior pide «Dispositivos cercanos»; del 10 al 12, la ubicación «Precisa». La app dice
  antes para qué es. Con Android 8 y 9 no pide nada.
- En Arka, Android pregunta si te quieres conectar a esa red.
- La red dura lo que dure encendido. Si otra app ya usa Wi-Fi Direct, no se toca: se dice.
- Pasar de un modo al otro no obliga a emparejar otra vez, pero sí a escanear el QR. Al quitar un teléfono, la red cambia de
  clave en el siguiente encendido y los demás tienen que escanear (con Android 8 y 9 la clave la pone el sistema).

## Repartir un modelo entre dos teléfonos (de prueba, 1.1.0-a1)

Para un modelo que no cabe en un teléfono. No va más rápido: los dos trabajan por turnos. Solo por la Wi-Fi de casa.

1. En el teléfono que ayuda: **Ayudar a otro teléfono**, Encender y Emparejar un teléfono. No necesita modelo.
2. Lee su QR con la cámara del que tiene el modelo, copia el texto y pégalo en **Repartir con otro teléfono**.
3. En el que ayuda, toca «Dejar entrar». Después, enciende el del modelo. Arka se conecta a este, como siempre.

La primera vez se manda más o menos la mitad del modelo; el que ayuda guarda las partes grandes y hay un botón para borrarlas.
Si el que ayuda se va, la respuesta a medias se pierde y se dice: el otro sigue solo si el modelo le cabe, y si no, se apaga. Los
dos teléfonos necesitan la misma versión. No se ha probado en teléfonos.

## Lo que no hace

- Solo genera texto. Ni archivos, ni órdenes, ni ajustes, ni imágenes. Las herramientas las ejecuta Arka, con sus preguntas.
- No guarda ni registra las conversaciones. La última queda en la memoria del modelo hasta que se apaga o llega otra.
- No arranca con el teléfono, no sale por datos móviles ni por una VPN, y se apaga si cae la Wi-Fi o la red directa.
- Algunas Wi-Fi (de invitados, hoteles) no dejan que sus aparatos se hablen: ahí sirve «Directo».

## Compilar y comprobar

Hace falta llama.cpp en el commit que dice `app/src/main/cpp/CMakeLists.txt`; su carpeta va en `llama.dir`
(`gradle.properties`, o `-Pllama.dir=…`). Con otro commit no compila.

```sh
./gradlew --max-workers=2 :app:testDebugUnitTest :app:lintDebug
./gradlew --max-workers=2 :app:assembleRelease
```

Las pantallas de las pruebas quedan en `app/build/capturas`.

### Medir el motor

El mismo motor, compilado para el ordenador, con un modelo de verdad. Mide y además prueba al cliente de Arka, el cifrado, el
servidor y el modelo juntos:

```sh
cmake -S app/src/main/cpp -B /ruta/motor -DLLAMA_DIR=/ruta/llama.cpp -DCMAKE_BUILD_TYPE=Release
cmake --build /ruta/motor -j4
./gradlew :app:testDebugUnitTest --tests '*MotorDeVerdad*' --tests '*PorLaRed*' --tests '*RepartoDeVerdad*' \
  -Pmotor.x86=/ruta/motor -Pmotor.modelo=/ruta/modelo.gguf
```

La prueba carga la variante `icelake` de ggml: en otro procesador hay que cambiarla. `RepartoDeVerdad` tiene los dos lados en un
proceso: con LFM2.5 8B, compila con `-DGGML_CPU_REPACK=OFF` o hacen falta más de 16 GB.

## Más

[`ARQUITECTURA.md`](ARQUITECTURA.md): cómo está hecho, el protocolo y los permisos. [`AGENTS.md`](AGENTS.md): reglas para
cambiarla. Licencias de lo que lleva dentro: `app/src/main/assets/licencias.txt`, también en la app.
