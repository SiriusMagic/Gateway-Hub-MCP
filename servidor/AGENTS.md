# Reglas para agentes

Lee antes `ARQUITECTURA.md`. Comprobar: `README.md`. Debe pasar todo; no desactives ni saltes pruebas, y lint sin avisos
nuevos (hoy son 11, todos conocidos: versiones más nuevas y espacio en disco).

- `Escucha` es el único sitio que abre un puerto. Nunca a todas las direcciones, nunca sin que la persona toque «Encender», y
  nunca al arrancar el teléfono.
- `P2p` es el único sitio que llama a Wi-Fi Direct y `GrupoDirecto` decide. No se quita un grupo que no lleve nuestro nombre, y
  todo camino que lo crea acaba en `acaba()`. La clave de la red no va en un error, un registro ni un `toString`.
- **Reparto** (`cpp/reparto.cpp`, `red/Puente.kt`): el RPC de ggml va dentro de la conexión cifrada. Nunca `transport.cpp`, ni
  `ggml_backend_rpc_start_server`, ni otro puerto, tampoco en 127.0.0.1. Una respuesta hecha con el enlace roto no se entrega. Quien
  usa el modelo desde Arka no puede usar la memoria, ni al revés: son dos listas de emparejados.
- El servidor solo genera texto. No añadas nada que lea archivos, cambie ajustes o ejecute algo por la red.
- Nada de lo que llega de fuera se registra, ni en logcat ni en un error.
- Quien no tiene token no gasta modelo ni memoria. Un dato nuevo en la petición pasa por la lista de `Peticion`, con su tope.
- El protocolo se cambia en las dos copias (`telefonoservidor/`, aquí y en `arka2/android/arka`) y, si Arka vieja deja de
  entenderlo, se sube `Tramas.VERSION`.
- `targetSdk` se queda en 36: con 37, Android pide otro permiso para la red local.
- Cada texto va en `values/` (inglés) y `values-es/`.
- Cambiar de llama.cpp: el commit está en `CMakeLists.txt`; repite «Medir el motor» y busca que las bibliotecas no usen red. Con él cambia
  `Puente.VERSION` (lo mira una prueba), y hay que releer `ggml-rpc.cpp`: `reparto.cpp` lo incluye entero.
- Documenta solo lo hecho y probado.
