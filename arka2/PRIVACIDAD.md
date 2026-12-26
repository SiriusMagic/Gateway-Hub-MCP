# Privacidad

Arka funciona en el teléfono. No tiene cuentas, anuncios ni estadísticas, y nadie
recibe los errores.

## Qué se guarda en el teléfono

Los chats, la memoria, los proyectos de Código, las frases enseñadas, las tareas, los modelos y los
últimos cierres. Está en el espacio privado de Arka y fuera de las copias de
seguridad de Android. Al desinstalar se borra.

La clave de tu Workflow, la del teléfono servidor y la de su red directa se cifran con el almacén de claves
de Android.

## Qué sale del teléfono

- **Descargar o buscar modelos**: Hugging Face recibe la petición, con la
  dirección IP como en cualquier descarga. Solo cuando lo haces tú.
- **Tu Workflow**: apagado de fábrica. Si lo enciendes y lo eliges en un chat,
  recibe la conversación visible de ese chat y las instrucciones del Pal. Un chat
  copiado de 1.1.2 cuenta igual. No recibe los otros chats, la memoria, las
  órdenes que hizo Arka ni las imágenes.
- **Teléfono servidor**: solo si lo emparejas y lo eliges. Ese teléfono recibe lo que
  se ve en el chat y las instrucciones del Pal y, en Código, los archivos que lea el
  modelo. Va cifrado por tu Wi-Fi o por la red que crea ese teléfono, sin pasar por internet, y solo al teléfono del QR,
  que no lo guarda ni lo registra. No recibe la memoria, los otros chats ni las
  imágenes. Aquí no se tapa nada: es un teléfono tuyo.
- **Tareas**: solo mandan su pregunta a tu Workflow, a la hora que pusiste.

Antes de salir hacia tu Workflow se tapan los códigos, claves, frases de recuperación, tarjetas y
cuentas que Arka reconoce. Va por patrones: alguno puede pasar.

Lo que hacen por su cuenta otras apps que Arka abre (una búsqueda web, un
reproductor) depende de ellas.

## El asistente del teléfono

Solo si la persona elige Arka en Android. Escucha desde el gesto hasta la primera
pausa, y el sonido no se guarda. Rechaza lo que Android le ofrece de la pantalla:
ni texto ni capturas. Bloqueado no hace nada. Lo que se dice en el panel no va a
tu Workflow, al teléfono servidor ni al historial de chats.

## Código

Los proyectos y sus conversaciones están en el teléfono y los lee solo el modelo del
teléfono, o el del teléfono servidor si lo elegiste; nunca tu Workflow. La página que se prueba no tiene internet. Un proyecto
solo sale si guardas o compartes su ZIP.

## Revisar una app

Se hace en el teléfono y sin internet. El archivo elegido se copia mientras se mira y
se borra al acabar. El informe no se guarda: se pierde al volver a la lista, y solo sale
si lo copias o lo compartes.

## Otras apps

- Solo las apps firmadas con la misma clave pueden pedirle textos o
  transcripciones. Lo que mandan es un dato: no entra en el chat ni en la memoria.
- Lo que compartes con Arka se queda en la caja hasta que tocas Enviar.

## Al actualizar desde 1.1.2

La copia de los chats y la mudanza de los modelos se hacen dentro del teléfono,
sin internet. El archivo antiguo, `chats.json`, sigue ahí después de copiarlo:
borrar un chat en Arka 2 no lo quita de ese archivo.

Para quitarlo: Ajustes › Arka › De tu Arka anterior › Borrar el archivo antiguo.
Solo aparece cuando la copia ha terminado. Antes de borrar dice cuántos chats se
copiaron y cuántos no se leyeron enteros; lo que no se leyó solo está ahí y se
pierde. Los chats copiados se quedan en el historial. También desaparece al
desinstalar Arka o borrar sus datos.
