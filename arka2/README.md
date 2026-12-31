# Arka 2

La aplicación de Arka: versión 2.3.10 (versionCode 117), en
`android/Arka-2.3.10.apk`. Sustituye a la 1.1.2, que queda en el historial de git
(`android/` del commit `9fe217e`).

Parte de PocketPal 1.25.1 (MIT, commit `ae0e943`). Su aviso está en
`LICENSE-POCKETPAL` y en la aplicación, en Acerca de › Licencias.

## Qué hay

- **Chat** con modelos GGUF dentro del teléfono, compañeros (Pals), modo de voz
  e historial.
- **Órdenes**: lo que escribe o dice la persona pasa primero por Arka («pon una
  alarma a las 7»). Si es una orden, la hace sin modelo y sin internet. Las
  órdenes se entienden en español.
- **Apps de la familia**: Arka las usa por un canal firmado del teléfono, si la
  persona lo permite.
- **Código** (2.1, de prueba): el modelo del teléfono escribe páginas web dentro de
  un proyecto, con vista previa sin internet.
- **Revisar una app** (2.2): qué puede hacer una app instalada o un APK, sin
  abrirlo ni instalarlo.
- **Teléfono servidor** (2.3, de prueba): otro teléfono tuyo, con Arka Servidor
  (`servidor/`), ejecuta el modelo y Arka lo usa por la Wi-Fi de casa o
  por una red que crea ese teléfono, sin router.
- **Ajustes › Arka**: apps conectadas, frases, memoria, salida a internet,
  tareas, seguridad y lo que viene de la versión anterior.
- **Tu Workflow**: un servidor propio de la persona, apagado de fábrica.
- **Desde otras apps**: «Compartir con», «Hablar con Arka» en los ajustes
  rápidos, atajos del icono, textos para Notas y transcripciones para Grabadora.
- **Al actualizar desde 1.1.2**: copia los chats y trae los modelos que entiende.

## Idiomas

Español e inglés, los dos completos: interfaz, avisos y respuestas de Arka. Sin
haber elegido, sale el del teléfono: español si es español de cualquier país; si
no, inglés. Los otros idiomas de PocketPal siguen en `src/locales/`, pero no se
ofrecen ni entran en el APK.

En inglés:

- Las órdenes se dan en español, y también «sí» y «no». La interfaz lo dice.
- Lo que devuelve una app de la familia (títulos, avisos suyos) sale tal como lo
  manda.
- Los nombres de los atajos del icono y del botón «Hablar con Arka» los pone
  Android: siguen el idioma del teléfono, no el elegido en Arka.

## Documentos

- `ARQUITECTURA.md`: cómo está hecho y qué pasa con los datos de 1.1.2.
- `PRIVACIDAD.md`, `PERMISOS.md`, `LICENCIAS.md`.
- `CHANGELOG.md`: qué trae cada versión y qué falta por probar.
- `AGENTS.md`: reglas para quien cambie el código.

## Compilar

JDK 21, Node 22, Android SDK con NDK 27.3.13750724 y CMake 3.22.1. Solo
arm64-v8a.

```sh
cd arka2
yarn install --frozen-lockfile
cd android
ANDROID_HOME=/ruta/al/sdk ./gradlew :app:assembleRelease --max-workers=2
```

Si Maven Central limita la IP (404 intermitentes y luego un conflicto de
capacidad `gradle813`), añade `-I gradle/central-espejo.init.gradle`.

El APK lleva las bibliotecas y el JavaScript comprimidos, para que pese menos de
100 MB. El publicado va en `android/`, como fichero normal de git y no en LFS.

Se firma con la clave de `~/.android/debug.keystore`, la misma que Arka 1.x: por
eso se instala encima y conserva los datos.

## Comprobar

```sh
yarn lint && yarn typecheck && yarn l10n:validate
yarn test --maxWorkers=2
yarn licenses:generate --check
(cd android && ./gradlew :arka:testDebugUnitTest :app:testDebugUnitTest --max-workers=2)
node scripts/analizar-apk.js android/app/build/outputs/apk/release/app-release.apk
```
