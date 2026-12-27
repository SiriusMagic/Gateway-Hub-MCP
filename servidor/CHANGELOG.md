# Arka Servidor: cambios

## 1.1.0-a1 (versionCode 4), de prueba, sin publicar

- **Un modelo entre dos teléfonos:** uno presta memoria y procesador al otro, por la Wi-Fi de casa. No va más rápido; sirve para que
  quepa un modelo mayor.
- **LFM2.5 8B**, un modelo de expertos (5,2 GB). Gratis; para uso comercial, solo por debajo de 10 millones de USD al año.
- Medidas en pantalla: tokens por segundo al leer y al escribir, el retraso de la red y la temperatura del otro teléfono.
- Si el otro teléfono se va, se dice, y se sigue solo si el modelo cabe.
- Al encender por primera vez, si el puerto elegido al azar está ocupado, se prueba otro.
- Sirve con Arka 2.3.0, sin cambios.

Probado en el ordenador con el motor de verdad. El reparto no se ha probado en ningún teléfono.

## 1.0.0 (versionCode 3)

- **Tu teléfono viejo ejecuta el modelo:** y Arka lo usa desde otro teléfono.
- **Por la Wi-Fi de casa o sin router:** en «Directo», este teléfono crea su propia red.
- **Se empareja con un QR:** vale una vez y dos minutos, y hay que tocar «Dejar entrar».
- **Solo escucha encendido:** al apagar, el puerto deja de existir. No guarda las conversaciones.
- Necesita Arka 2.3.0 en el otro teléfono; para ir sin router, con Android 10 o posterior.

El propietario recibió las versiones de prueba (Arka 2.3.0-a2 y Arka Servidor 1.0.0-a2) y dio el visto bueno para publicarlas; estas
solo cambian el número de versión. No consta con qué teléfonos ni en qué modo las probó.

## 1.0.0-a2 (versionCode 2), de prueba

- **Directo, sin router:** se elige antes de encender. Este teléfono crea su propia red con Wi-Fi Direct y Arka entra con el
  mismo QR. La Wi-Fi de casa sigue siendo lo de fábrica.
- La red se quita al apagar, si algo falla y, si Android cerró la app, al volver a abrirla. La de otra app no se toca.
- Cambiar de modo no obliga a emparejar otra vez; solo a escanear.
- Permisos nuevos, solo para «Directo» y pedidos al encender: «Dispositivos cercanos» (Android 13 o posterior) o la ubicación
  (del 10 al 12).
- Sirve con Arka 2.3.0-a1 en la Wi-Fi de casa; «Directo» necesita la 2.3.0-a2.
- Al apagar se espera a que el puerto deje de existir: con el teléfono ocupado, tardaba unos milisegundos más.

Wi-Fi Direct no se ha probado en ningún teléfono.

## 1.0.0-a1 (versionCode 1), de prueba

- Un teléfono viejo ejecuta el modelo y Arka 2.3 lo usa por la Wi-Fi de casa, cifrado.
- Se empareja con un QR de un solo uso y un toque en este teléfono. Se ven y se quitan los teléfonos emparejados.
- Apagado de fábrica, con aviso fijo y botón «Apagar». Sin la Wi-Fi, se apaga.
- Tres modelos para descargar, o uno tuyo en GGUF.
- Va más despacio si se calienta, y se para si quema o queda menos del 15 % de batería sin cargar.
- En español y en inglés.

Sin probar en un teléfono todavía. Falta Wi-Fi Direct.
