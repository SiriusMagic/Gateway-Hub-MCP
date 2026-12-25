# Permisos

`ManifiestoTest` falla si esta lista cambia en el manifiesto.

## Los pide Android al usarlos

| Permiso                                           | Para qué                                                  |
| ------------------------------------------------- | --------------------------------------------------------- |
| `RECORD_AUDIO`                                    | Hablar con Arka                                           |
| `CAMERA`                                          | Fotos para un modelo que ve imágenes                      |
| `POST_NOTIFICATIONS`                              | Descargas, lectura en voz alta y respuestas de las tareas |
| `READ_CONTACTS`, `CALL_PHONE`                     | «Llama a Ana»                                             |
| `ANSWER_PHONE_CALLS`                              | «Contesta», «cuelga»                                      |
| `WRITE_SETTINGS`                                  | «Baja el brillo». Se da en los ajustes de Android         |
| `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE` | Solo Android 8 y 9: exportar a Descargas                  |

## Sin preguntar

| Permiso                                                                         | Para qué                                         |
| ------------------------------------------------------------------------------- | ------------------------------------------------ |
| `INTERNET`, `ACCESS_NETWORK_STATE`                                              | Descargar modelos y, si se enciende, tu Workflow |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `RUN_USER_INITIATED_JOBS` | Descargas largas y transcripciones               |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK`                                             | Leer en voz alta con la pantalla apagada         |
| `WAKE_LOCK`                                                                     | Acabar una descarga o una transcripción          |
| `RECEIVE_BOOT_COMPLETED`                                                        | Volver a poner la hora de las tareas al encender |
| `SET_ALARM`                                                                     | «Pon una alarma a las 7»                         |
| `KILL_BACKGROUND_PROCESSES`                                                     | «Cierra Spotify»                                 |
| `VIBRATE`                                                                       | Vibrar al tocar                                  |
| `USE_BIOMETRIC`, `USE_FINGERPRINT`                                              | Los añade la biblioteca del almacén de claves    |

## Entre las apps de la familia

`LINK`, `SUMMARY` y `ACT` son de tipo `signature`: solo los tienen las apps
firmadas con la misma clave. Android añade además
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, interno de Arka.

## Cambios

2.0.0-a5 no añade ni quita ninguno respecto a a4. Traer los datos de 1.1.2 y
mantener el modelo al salir no necesitan permisos.
