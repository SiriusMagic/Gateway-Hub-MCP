# Reglas para agentes

Lee antes `ARQUITECTURA.md`.

## Comprobar

- `yarn lint`, `yarn typecheck`, `yarn test`, `:arka:testDebugUnitTest` y
  `:app:testDebugUnitTest` deben pasar. No desactives ni saltes pruebas.
- Al cambiar dependencias: `yarn licenses:generate`.
- Los cambios en bibliotecas van en `patches/` (patch-package).
- Cada texto nuevo va en `src/locales/en.json` y `es.json`.
- Los documentos cuentan solo lo hecho y probado. Lo no probado en un teléfono
  se dice.

## Textos

- Todo texto que ve la persona va en español e inglés, en el mismo cambio. En la
  interfaz, `es.json` y `en.json`; en Kotlin, `t("es", "en")` o `Dos("es", "en")`
  de `Idioma.kt`; en avisos, `values/` (inglés) y `values-es/`, leídos con
  `Idioma.textos(contexto)`.
- Una orden nueva necesita su pregunta, su respuesta y su nombre en inglés en
  `SkillWords.kt`, un ejemplo en `Examples.kt` y su sitio en `SkillEffects` (si lee
  o si cambia algo).
- Falta uno y fallan `TextosTest`, `locales.test.ts` y `validate-l10n.js`.

## Seguridad

- Todo lo que sale a internet pasa por `src/net/`, `red/NetGate.kt` o, para tu
  Workflow, `data/InternetExit.kt`. Al teléfono servidor solo se llama desde
  `telefonoservidor/cliente`. `src/net/__tests__/guardia.test.ts` falla si
  no. Nada abre un puerto.
- Solo el texto de la persona llega a Arka como orden; nunca el del modelo, el
  de tu Workflow, el del teléfono servidor ni el de otra app. Lo que viene de fuera o de un chat antiguo
  lleva `metadata.soloModelo`.
- Lo que falta por confirmar (`espera`) nunca se muestra como hecho.
- El modelo no ve las órdenes que resolvió Arka (`MODELO_VE_ORDENES`).
- Exportado sin permiso solo están el icono y «Compartir con», que únicamente
  rellena la caja. Lo que usan las apps de la familia pide `ACT` (`signature`) y
  comprueba la firma en cada llamada. `ManifiestoTest` tiene la lista exacta de
  componentes y permisos.
- El panel del asistente solo lo abre Android. No añadas una actividad para
  `ASSIST`: la abriría cualquier app. Una orden nueva pide un toque en el panel
  mientras no esté en `ReglaDelPanel` como inofensiva.
- No quites comprobaciones del canal entre apps: firma, `OriginRules`,
  `OutgoingCalls`.

- El agente de Código no recibe herramientas nuevas sin pensar qué pasa si un archivo
  importado le da órdenes. Nada de red, de otras apps ni de borrar sin preguntar.
  Lo hecho se cuenta comparando archivos, nunca por lo que dice el modelo.

- Teléfono servidor: su token, su huella, su dirección y la clave de su red no pasan a JavaScript. La
  red directa solo se pide desde `servidor/RedDelServidor`, y todo camino la suelta. Lo que
  contesta es texto no fiable. Si falla, no se cambia de modelo sin que la persona toque.
  El protocolo se cambia en las dos copias (aquí y en `servidor/`).

- Revisar una app: el APK es hostil. Un bucle que decida el archivo pasa por `Gasto`, y
  un texto suyo por `limpio` antes de enseñarse. Al modelo no le llega ninguno.
  Una regla nueva en `Poderes` dice «puede» y lleva su prueba.

## Trampas conocidas

- Los relojes de JavaScript (`setTimeout`) se paran con Arka en segundo plano.
  Para soltar un modelo, usa `nativa.avisarLuego` (`motor/SoltarLuego.kt`).
- El modelo lo lleva la interfaz. Para prestarlo a otra app hay un solo sitio:
  `MotorDeArka.pide`.
- En una tienda MobX, un campo sin valor inicial no se observa: ponle
  `= undefined`.
- Los ficheros de 1.1.2 no se borran ni se cambian de formato sin que la persona
  lo pida.
- Las bibliotecas nativas van comprimidas en el APK: nada puede cargarlas desde
  dentro de él. `System.loadLibrary` y SoLoader las buscan donde Android las
  extrajo (`BibliotecasTest`).
