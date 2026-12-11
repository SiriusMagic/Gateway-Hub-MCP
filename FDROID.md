# Publicar Arka en F-Droid

Paquete `com.zirakusa.gatewayhub` · versión 0.10.9 (67).

## Qué ya está listo
- `fastlane/metadata/android/es-ES/` y `en-US/`: nombre, descripción corta y larga, novedades de la versión
  `67` e icono de 512 px. F-Droid los lee solo desde el repo.
- `tools/fdroid_capturas.sh`: corre las pruebas de pantallas (Roborazzi, sin emulador) y copia las capturas reales a
  `fastlane/metadata/android/en-US/images/phoneScreenshots/`. Store muestra esas mismas capturas.
- `fdroid/com.zirakusa.gatewayhub.yml`: borrador de la receta para fdroiddata.
- Dependencias: todas libres (AndroidX, Kotlin y las del propio repo). Sin Google Play Services, Firebase ni rastreadores.

## Qué falta antes de enviar
- **Licencia:** ✅ Apache-2.0 (archivo `LICENSE`, la misma de Stone y Stone Video). Elegida por ti el 11 dic 2026.
- **Capturas:** correr `tools/fdroid_capturas.sh` donde haya SDK de Android y subir los PNG.
- **Etiqueta de versión:** F-Droid compila desde una etiqueta (`v0.10.9`) y busca las nuevas solas.
- **APK dentro del repo:** el escáner de F-Droid lo marca; la receta lo borra antes de compilar (`rm:`).
- **Firma:** F-Droid firma con su propia clave. Quien instale desde F-Droid no podrá actualizar desde Store (Store
  exige la firma de la familia) y al revés. Para que sean la misma app habría que usar compilaciones reproducibles
  con una clave de publicación propia (no la de depuración).
- llama.cpp y whisper.cpp (MIT) se pasan como srclibs; puede que haya que añadir sus srclibs a fdroiddata.
- Solo arm64-v8a: F-Droid lo acepta, pero la app no aparecerá en teléfonos de 32 bits.
- La parte `src/` (Worker de Cloudflare) no entra en el APK; F-Droid solo construye `android/`.

## Reglas de F-Droid revisadas (11 dic 2026, f-droid.org/docs)
- **3 meses de desarrollo público:** F-Droid pide al menos 3 meses de desarrollo a la vista antes de incluir una app,
  salvo que ya tenga usuarios probados o que el autor ya mantenga otras apps en F-Droid. Este repo existe desde el
  18 nov 2026: cumple los 3 meses el **18 feb 2027**. Una vez que una app de la familia esté dentro, las demás pueden pedir la excepción.
- **Bloque de dependencias:** el APK ya no lleva el bloque cifrado de dependencias de Google Play
  (`dependenciesInfo` apagado en `app/build.gradle.kts`); el escáner de F-Droid lo rechaza.
- **Receta:** formato actual de fdroiddata (AntiFeatures con motivo en inglés, versiones entre comillas). Al enviar,
  `commit:` lleva el hash completo del commit de la etiqueta, no el nombre de la etiqueta.
- **ID de la app:** `com.zirakusa.*` debe corresponder a un dominio tuyo o libre; F-Droid rechaza un ID que use el
  dominio de otra persona.
- **Sin rastreadores, anuncios ni bibliotecas cerradas:** revisado, no hay.
- **Modelos de IA:** baja modelos (datos, no programas) de Hugging Face cuando el usuario lo pide; no baja código
  ejecutable, que F-Droid prohíbe sin permiso explícito. Su «analytics» es local; si los revisores preguntan, aclararlo.
- **Categoría:** ahora «AI Chat» y «System» (la lista nueva de F-Droid tiene «AI Chat»).

## Antifunciones (avisos que F-Droid mostrará)
- **NonFreeNet:** DeepSeek (clave propia, opcional) y descarga de modelos desde Hugging Face.

## Enviar (paso tuyo)
Abrir un merge request en https://gitlab.com/fdroid/fdroiddata con `fdroid/com.zirakusa.gatewayhub.yml` como
`metadata/com.zirakusa.gatewayhub.yml`, o pedirlo en https://gitlab.com/fdroid/rfp/-/issues. Nada se ha enviado todavía.

## Ficha en Store (`tienda/ficha.json`)

Store muestra «Acerca de esta app» como Google Play. Lo que sale solo del repositorio (descripción, capturas,
permisos del manifiesto, procesadores, Android mínimo, licencia) no hace falta escribirlo. `tienda/ficha.json` añade lo
que no se puede deducir: etiquetas, quién la ofrece, fecha de lanzamiento y «Seguridad de los datos» (qué envía a
otros servicios, qué recopila y si va cifrado). Revísala si la app empieza a usar un servicio nuevo. F-Droid no la lee.
