# Permisos

`ManifiestoTest` falla si esta lista cambia en el manifiesto.

## Los pide Android al usarlos

| Permiso                                           | Para qué                                                            |
| ------------------------------------------------- | ------------------------------------------------------------------- |
| `RECORD_AUDIO`                                    | Hablar con Arka, también en el panel del asistente                  |
| `CAMERA`                                          | Fotos para un modelo que ve imágenes, y el QR del teléfono servidor |
| `POST_NOTIFICATIONS`                              | Descargas, lectura en voz alta y respuestas de las tareas           |
| `READ_CONTACTS`, `CALL_PHONE`                     | «Llama a Ana»                                                       |
| `ANSWER_PHONE_CALLS`                              | «Contesta», «cuelga»                                                |
| `WRITE_SETTINGS`                                  | «Baja el brillo». Se da en los ajustes de Android                   |
| `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE` | Solo Android 8 y 9: exportar a Descargas                            |

## Sin preguntar

| Permiso                                                                         | Para qué                                                             |
| ------------------------------------------------------------------------------- | -------------------------------------------------------------------- |
| `INTERNET`, `ACCESS_NETWORK_STATE`                                              | Descargar modelos y, si los usas, tu Workflow y el teléfono servidor |
| `CHANGE_NETWORK_STATE`                                                          | Pedir la red directa del teléfono servidor (Android 10 o posterior)  |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `RUN_USER_INITIATED_JOBS` | Descargas largas y transcripciones                                   |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK`                                             | Leer en voz alta con la pantalla apagada                             |
| `WAKE_LOCK`                                                                     | Acabar una descarga o una transcripción                              |
| `RECEIVE_BOOT_COMPLETED`                                                        | Volver a poner la hora de las tareas al encender                     |
| `SET_ALARM`                                                                     | «Pon una alarma a las 7»                                             |
| `KILL_BACKGROUND_PROCESSES`                                                     | «Cierra Spotify»                                                     |
| `VIBRATE`                                                                       | Vibrar al tocar                                                      |
| `USE_BIOMETRIC`, `USE_FINGERPRINT`                                              | Los añade la biblioteca del almacén de claves                        |

## Entre las apps de la familia

`LINK`, `SUMMARY` y `ACT` son de tipo `signature`: solo los tienen las apps
firmadas con la misma clave. Android añade además
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, interno de Arka.

## El asistente

Ser el asistente no es un permiso de Arka: lo elige la persona en Android. Sus
servicios exigen a quien los llame:

| Servicio                                | Exige                                      |
| --------------------------------------- | ------------------------------------------ |
| `ArkaAsistente`, `SesionesDelAsistente` | `BIND_VOICE_INTERACTION`: solo el sistema  |
| `SinDictado`                            | `RECORD_AUDIO`: no reconoce ni oye a nadie |

## Cambios

2.3.0-a2 añade `CHANGE_NETWORK_STATE`. Sin él, Android no deja pedir la red directa del
teléfono servidor (`ConnectivityManager.requestNetwork`). No se pregunta, porque Android ya
pregunta por esa red en concreto cuando Arka la pide. Arka no pide la ubicación ni
«Dispositivos cercanos»: no busca redes, pide una por su nombre.

2.3.0-a1 no pide ninguno nuevo. La cámara sirve además para leer el QR.

2.2.0 no pide ninguno nuevo ni cambia qué apps ve Arka. «Revisar una app» usa las que
ya veía (las que tienen icono) y el selector de Android. Quién tiene activa la
Accesibilidad, la lectura de notificaciones o la administración lo puede leer
cualquier app sin permiso.

2.1.0 no pide ninguno nuevo. Abrir y guardar un ZIP o una carpeta usa el selector
de Android: Arka solo ve lo que la persona elige.

2.0.1 no pide ninguno nuevo.

2.0.0-a6 no añade ni quita ninguno respecto a a5. Los idiomas y borrar el archivo
de chats antiguo no necesitan permisos.
