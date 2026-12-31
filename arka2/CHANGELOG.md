# Arka 2: cambios

Qué trae cada versión para quien la usa: `CHANGELOG.md` de la raíz. Aquí, el
detalle de cada versión interna. Lo que dice cada una sobre pruebas en un
teléfono es lo que se sabía entonces.

## 2.3.10 (versionCode 117)

- **Buscar en una carpeta (Filem 1.2.1):** «busca el archivo factura en descargas», «busca el documento contrato en la carpeta documentos». Sirve con descargas, documentos, música, fotos, cámara, imágenes y videos; sin carpeta, busca en todo el teléfono.

## 2.3.9 (versionCode 116)

- **El video, juntos (Stone Video 1.2.0):** «comparte el sonido del video con los demás teléfonos», «únete al video de otro teléfono», «quién está oyendo mi video» y «sal de escuchar juntos en Stone Video». Sin decir «video», sigue siendo la música de Stone. Quién entra lo decides tú en la pantalla.

## 2.3.8 (versionCode 115)

- **Entrenar con la voz (Stone Focus 0.2.0):** «cómo va mi entrenamiento», «pausa el entrenamiento», «sigue con el entrenamiento», «serie hecha», «cuánto entrené esta semana», «mi récord en sentadilla» y «qué rutinas tengo». Empezar, terminar y borrar lo haces tú en Stone Focus.

## 2.3.7 (versionCode 114)

- **Geología (Brújula 1.2.0):** «qué rocas medí», «qué fallas medí», «cuál fue la última roca que medí», «cuánto buza la medida 4 en un corte a 90 grados» y «dónde se cruzan las medidas 1 y 2». Solo lee: medir, corregir y borrar lo haces tú en Brújula. No dice dónde las tomaste ni lee las fotos.

## 2.3.6 (versionCode 113)

- **Laboratorio (Herramientas 1.3.0):** «qué sacudidas guardó el teléfono», «está encendido el sismógrafo», «un motor que vibra a 3,5 milímetros por segundo está bien», «a qué distancia cayó el rayo si el trueno tardó 4 segundos», «cuánto tarda en caer una piedra desde 10 metros» y el periodo de un péndulo. Solo lee y calcula: el micrófono, la cámara y el sismógrafo se encienden siempre a mano, en la pantalla de Herramientas.

## 2.3.5 (versionCode 112)

- **Escuchar juntos (Stone 2.2.0):** «escuchar juntos» o «haz un jam» abre la función en Stone para que varios teléfonos oigan lo mismo; «únete al jam» busca a quien pone la música. También «quién está escuchando conmigo», «que todos puedan poner canciones», «este teléfono es el altavoz izquierdo» y «sal del jam». Dejar entrar a alguien se hace siempre en la pantalla, comparando el código. Stone tiene que estar abierto para empezar.

## 2.3.4 (versionCode 111)

- **Gigas es una sola app:** «abre Gigas» abre la del negocio. Quien tenga la antigua del cliente la sigue usando igual.
- **«Cuánto me deben los vendedores»:** lo responde Gigas con el cupo fiado de cada uno. Solo lee.
- **«Cuánto vendí este mes»** (o esta semana, o el mes pasado) y **«cuánta gente hay conectada a mi wifi»:** los responde Gigas 0.8.0, solo al dueño. No dicen códigos ni nombres de clientes.

## 2.3.3 (versionCode 110)

- **Pregunta por tus gigas:** «cuántas gigas me quedan» lo responde Gigas; «cuánto vendí hoy» o «cuánto le queda al código K7MX-Q2PA», Gigas Vendedor. Las dos en su versión 0.6.0 o posterior y con la conexión con Arka encendida. Solo leen.
- **Recargar y cobrar, siempre con tu dedo:** «recarga mis gigas» y «escanea el QR para cobrar» solo abren esa pantalla. Arka no cobra ni recarga.

## 2.3.2 (versionCode 109)

- **Pregúntale por tu teléfono:** «cómo está mi batería», «qué procesador tiene mi teléfono», «cuánta RAM tengo libre» o «qué pruebas del teléfono fallaron». Lo responde Stone Bench 0.2.0 o posterior, con la conexión con Arka encendida en sus Ajustes. Solo lee.

## 2.3.1 (versionCode 108)

- **«Iguala el volumen de mis canciones»** (y «deja de igualar el volumen»): lo hace Stone 2.1.0 o posterior.

## 2.3.0 (versionCode 107)

Lo mismo que 2.3.0-a2, publicada con el visto bueno del propietario. Una prueba nueva hace
que varios hilos pidan, corten y pierdan la red directa a la vez.

## 2.3.0-a2 (versionCode 106), de prueba

- **Teléfono servidor sin router.** Con Arka Servidor 1.0.0-a2 en «Directo», Arka entra en
  la red que crea el otro teléfono. Hace falta Android 10 o posterior aquí; en el 8 y el 9
  se dice que solo vale la Wi-Fi de casa.
- Solo Arka usa esa red. La suelta a los dos minutos sin uso o al elegir otro modelo.
- Pasar de la Wi-Fi de casa a «Directo», o al revés: se escanea el QR, sin emparejar otra vez.
- Si no se puede entrar o la red se pierde, se dice y se ofrece el modelo de aquí.
- «Cancelar» también vale mientras se comprueba la conexión.
- Las órdenes son las mismas y valen para los dos modos.
- Permiso nuevo: `CHANGE_NETWORK_STATE`, que Android no pregunta (`PERMISOS.md`).

La red directa no se ha probado en ningún teléfono.

## 2.3.0-a1 (versionCode 105), de prueba

- **Teléfono servidor**, en Ajustes. Otro teléfono tuyo con Arka Servidor 1.0.0-a1
  ejecuta el modelo y Arka lo usa por la Wi-Fi de casa, cifrado. Se empareja escaneando
  su QR o pegando el código, y tocando «Dejar entrar» en el otro.
- Sale en el selector de modelos como «Modelo de <nombre>». El chat dice siempre cuándo
  contesta el otro teléfono.
- Si no contesta, se dice y se ofrece el modelo de aquí. Nunca cambia solo.
- Código también puede usarlo, si su contexto llega a 8.192.
- «Usa el teléfono servidor», «deja de usar el teléfono servidor» y «abre teléfono
  servidor».
- Arka sigue sin abrir ningún puerto y sin permisos nuevos.

Sin probar entre dos teléfonos: la Wi-Fi real, el Keystore dentro del cifrado, la
cámara leyendo el QR y la velocidad. Falta Wi-Fi Direct.

## 2.2.0 (versionCode 104)

La 2.2.0-a2 con el número definitivo. El propietario la recibió y dio el visto bueno para
publicarla.

## 2.2.0-a2 (versionCode 103), de prueba

- **Revisar una app**, en el menú. Se elige un APK, APKS, APKM o XAPK, o una app
  instalada, y dice en palabras qué puede hacer, con el permiso o componente que lo
  prueba. Sin internet, sin abrirla y sin instalarla.
- Avisa de combinaciones que dan que pensar (Accesibilidad y dibujar encima, leer
  códigos y manejar la pantalla) sin acusar: «puede», y siempre dice que no ver
  señales no quiere decir que sea segura.
- **Quién manda en tu teléfono ahora**: qué apps tienen activa la Accesibilidad, la
  lectura de notificaciones o la administración, y cuáles son el teclado y los SMS.
- El detalle: firma (la comprueba Android) y si es la misma que la instalada, SHA-256,
  permisos, componentes abiertos, bibliotecas, archivos, direcciones web y clases, con
  buscador. El informe se copia o se comparte.
- «¿Es un virus? ¿Es segura?»: dice que Arka no puede saberlo y qué hacer mientras.
- Las claves que parezca haber dentro se cuentan, pero no se enseñan.
- «Analiza un apk», «abre Rea» y «qué puede hacer la app WhatsApp» la abren desde el
  chat. Lo que sigue al nombre es de la pregunta: «…y llama a Ana» no llama a nadie.
- Sin permisos nuevos.

Con pruebas automáticas y sin ver en un teléfono. Lo que leen los lectores (nombre,
versión, permisos, componentes, firma y clases) coincide con aapt2, apksigner y
dexdump en 37 APK de verdad, y 5.350 copias estropeadas al azar no los tiraron.

a2 quita las preguntas al modelo que tenía la a1: medido, el de 2B decía «no, no es un
virus» y negaba cosas que el informe afirmaba. También deja de decir que una firma es
mala cuando Android contesta sin decir quién firmó.

## 2.1.0 (versionCode 102)

La 2.1.0-a2 con el número definitivo. El propietario probó esa en su teléfono y dice que
todo funciona bien.

## 2.1.0-a2 (versionCode 101), de prueba

- **Código**, en el menú. Se pide una página y el modelo del teléfono la escribe, sin
  internet: conversación, página funcionando, archivos y cambios.
- Nada se guarda solo. Se ven los cambios línea a línea antes de guardar, y cada
  petición se puede deshacer. Borrar pregunta siempre.
- Dice qué archivos cambiaron de verdad, aunque el modelo diga otra cosa, y si se
  cortó o se atascó.
- Los errores de la página se enseñan con su archivo y su línea, y se pueden mandar
  a corregir con un toque.
- Se puede empezar desde un ZIP o una carpeta (se copia) y sacar un ZIP.
- Propone Qwen3.5 2B (1,3 GB) y, más acertado pero más lento, el 4B (2,7 GB). Vale
  cualquier modelo del teléfono, con 8.192 de contexto.
- «Abre Código» y «hazme una página web que…» la abren desde el chat. Antes esa
  segunda frase la contestaba el modelo en el chat; ahora no.
- Sin permisos nuevos.
- a2: lo que se cuenta de la página («…con un reloj y pon una alarma a las 7») ya no se
  hace también en el teléfono; un archivo que se cortó a medias no se guarda; y una
  página con una etiqueta o un estilo sin cerrar ya no deja a Código esperando.

Con pruebas automáticas. El agente se midió en un ordenador con el modelo 2B de verdad:
once encargos, dos veces, y 17 de 22 salieron bien. Los que fallan hacen algo distinto
de lo pedido o una parte.

## 2.0.1 (versionCode 100)

La 2.0.1-a2 con el número definitivo. El propietario probó esa en su teléfono y la
aprobó.

## 2.0.1-a2 (versionCode 99), de prueba

- Las preguntas del panel ya no dicen «Di «sí» o «no»»: allí solo vale tocar. Las
  de la alarma y las del walkie-talkie se entienden mejor.
- «Sí, apaga la alarma de las 7» ponía una alarma a las 7. Ahora abre Reloj.
- «Manda un mensaje a Ana que diga ya voy» escribe «ya voy», no «diga ya voy».

## 2.0.1-a1 (versionCode 98), de prueba

- **Arka puede ser el asistente del teléfono.** De fábrica no lo es: se elige en
  Android desde Ajustes › Arka › Asistente del teléfono. El gesto abre un panel de
  voz desde abajo, sin abrir la app. Hace las mismas órdenes que el chat; lo demás
  lo contesta el modelo si ya está cargado y, si no, se sigue en Arka.
- Con el teléfono bloqueado no escucha, no obedece y no enseña nada. Bloquearlo a
  mitad lo corta y borra lo pendiente.
- Llamar, contestar, colgar, escribir a alguien, buscar en internet, guardar en
  la memoria, borrar y compartir piden tocar «Sí» en el panel. De voz no vale.
- No lee la pantalla ni hace capturas, no escucha de fondo y otra app no puede
  abrirlo. Desde el panel no sale nada a tu Workflow. Sin permisos nuevos.
- Usa el modelo de voz del dictado. Whisper se compila también en `:arka`, para no
  esperar a la interfaz.

Con pruebas automáticas. Whisper se probó en un ordenador; el panel, el gesto y
el micrófono, en ningún teléfono todavía.

## 2.0.0 (versionCode 97)

- El APK va comprimido: 89 MB en vez de 213. Android extrae las bibliotecas al
  instalar, y Arka descomprime el JavaScript en memoria al abrirse.
- Cinco frases para Stone 2.0: `library_formats` («¿Qué formatos hay en mi
  música?», «¿Cuántos MP3 tengo?»), `backup_import_lite` («Trae mis listas de Stone
  Lite»), `metadata_undo` («Deshaz el último cambio de etiquetas») y
  `stone_troubleshoot` («¿Por qué no suena esta canción?»).
- Con Stone cerrada, o si no apruebas algo en ella, Arka lo dice en tu idioma.

El propietario probó la versión anterior en su teléfono y dice que todo funciona.
El APK comprimido y las frases nuevas tienen pruebas automáticas; en un teléfono,
no.

## 2.0.0-a7 (versionCode 96)

- **El modelo sigue cargado 5 minutos al salir**, de fábrica. Quien venga de a5 o
  a6 lo tendrá encendido una vez, aunque estuviera apagado; después vale lo que
  elija. Se suelta antes si Android avisa de poca memoria.
- **Cohere Transcribe 2.0** vuelve como opción en Reconocimiento de voz: 451 MB,
  se descarga solo si lo pides y se comprueba. Vale para dictar y para lo que
  manda Grabadora. Si lo tenías en 1.1.2 se aprovecha, sin descargarlo otra vez.
- **Seguridad: la vista previa de páginas HTML ya no deja salir datos.** A pantalla
  completa, una página podía mandar un formulario o usar WebRTC aunque Arka no
  tuviera la salida a internet encendida. Ahora corre aislada. En un teléfono con
  un WebView muy antiguo se enseña sin sus programas, y se dice.
- Si una página gasta toda la memoria se para ella, no Arka.
- El WebView ya no manda a Google estadísticas de uso ni consultas de Safe Browsing.

Cohere se probó en un ordenador con el modelo real, no en un teléfono: allí falta
medir su velocidad y su memoria. Si se atasca en un trozo, lo parte y reintenta; lo
que no entiende acaba en «…».

Sin probar en un teléfono: la vista previa nueva. Sus documentos se probaron en
Chromium de escritorio con 51 casos; ninguno sacó nada. `dns-prefetch` y
`preconnect` no se pudieron medir allí: se comprobó que la página no puede crear
las etiquetas que los piden.

## 2.0.0-a6 (95)

- **Español e inglés, completos.** También lo que contesta Arka, las tareas, las
  transcripciones, las descargas y lo que viene de 1.1.2. Quien tenía otro idioma
  pasa a inglés; el español de cualquier país, a español. Los demás ya no se
  ofrecen ni ocupan sitio en el APK.
- En inglés, las órdenes se siguen dando en español. La interfaz lo dice. A una
  pregunta de Arka se puede contestar también «yes» o «no thanks».
- **Borrar el archivo de chats antiguo**, en De tu Arka anterior: solo cuando la
  copia ha terminado, y tras decir cuántos chats se copiaron y cuántos salieron
  dañados.
- Sin elegir idioma, Arka usa el del teléfono. Antes empezaba siempre en español.
- Arreglado: las fechas no cambiaban de idioma hasta volver a abrir Arka.

Sin probar en un teléfono: el cambio de idioma y borrar un archivo de chats real.

## 2.0.0-a5 (94)

- **Tus chats de 1.1.2 pasan al historial.** Se copian una vez; el archivo
  antiguo no se toca. Repetir un mensaje antiguo nunca da una orden. Los chats en
  los que contestó un servidor añadido llevan un aviso.
- **Los modelos descargados se aprovechan.** Arka comprueba los que entiende y
  los mueve, sin descargarlos otra vez. Si algo falla, siguen donde estaban.
- **De tu Arka anterior**, en Ajustes › Arka: qué se trajo, qué no y cuánto
  ocupa. Nada se borra sin tocarlo y confirmarlo.
- **Mantener el modelo unos minutos al salir**, apagado de fábrica: 5 minutos, o
  menos si Android avisa de poca memoria.
- Arreglado: tras transcribir para Grabadora con Arka en segundo plano, el modelo
  de voz se quedaba cargado hasta volver a Arka. El reloj que lo suelta se paraba.
- Documentos de Arka 2.

Sin probar en un teléfono: actualizar 1.1.2 con datos reales, cuánto tarda en
comprobar un modelo grande, que el motor abra cada modelo antiguo, y qué hace
Android con el modelo cargado al salir (cuándo avisa, congela o cierra Arka).

No pasan a Arka 2: las frases que aprendió el modelo, las ampliadas con IA, las
habilidades importadas y los ajustes de voz y tono. Sus ficheros se quedan.

## 2.0.0-a4 (93)

- Textos para Notas con las reglas de Arka o el modelo del teléfono, y
  transcripciones para Grabadora, con Arka abierta.
- «Compartir con» Arka, «Hablar con Arka» en los ajustes rápidos y atajos del
  icono.
- La salida a internet tapa también frases de recuperación y claves de API.

## 2.0.0-a3

- Salida a internet propia, apagada de fábrica, y «Tu Workflow» en el chat.
- Páginas de apps conectadas, memoria, frases, seguridad y tareas.

## 2.0.0-a2

- Las órdenes de 1.1.2 en el chat, sin modelo y sin internet, y el canal con las
  apps de la familia.

## 2.0.0-a1

- PocketPal 1.25.1 como base, sin cuentas, compras, servicios de Google,
  servidor local ni búsqueda web. Una sola puerta de red.
