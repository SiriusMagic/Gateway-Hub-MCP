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
- **Licencia:** ❌ **Falta.** Sin un archivo `LICENSE` con una licencia libre F-Droid no publica la app. Stone y Stone Video usan Apache-2.0; usar la misma es lo más simple. Es decisión tuya.
- **Capturas:** correr `tools/fdroid_capturas.sh` donde haya SDK de Android y subir los PNG.
- **Etiqueta de versión:** F-Droid compila desde una etiqueta (`v0.10.9`) y busca las nuevas solas.
- **APK dentro del repo:** el escáner de F-Droid lo marca; la receta lo borra antes de compilar (`rm:`).
- **Firma:** F-Droid firma con su propia clave. Quien instale desde F-Droid no podrá actualizar desde Store (Store
  exige la firma de la familia) y al revés. Para que sean la misma app habría que usar compilaciones reproducibles
  con una clave de publicación propia (no la de depuración).
- llama.cpp y whisper.cpp (MIT) se pasan como srclibs; puede que haya que añadir sus srclibs a fdroiddata.
- Solo arm64-v8a: F-Droid lo acepta, pero la app no aparecerá en teléfonos de 32 bits.
- La parte `src/` (Worker de Cloudflare) no entra en el APK; F-Droid solo construye `android/`.

## Antifunciones (avisos que F-Droid mostrará)
- **NonFreeNet:** DeepSeek (clave propia, opcional) y descarga de modelos desde Hugging Face.

## Enviar (paso tuyo)
Abrir un merge request en https://gitlab.com/fdroid/fdroiddata con `fdroid/com.zirakusa.gatewayhub.yml` como
`metadata/com.zirakusa.gatewayhub.yml`, o pedirlo en https://gitlab.com/fdroid/rfp/-/issues. Nada se ha enviado todavía.
