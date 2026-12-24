# Arka 2.0 (en construcción)

Versión interna: compila y se puede probar, pero **no está lista para
personas**. Parte de PocketPal 1.25.1 (MIT, commit `ae0e943`); su aviso está en
`LICENSE-POCKETPAL` y en la aplicación, en Acerca de › Licencias. La
aplicación publicada sigue siendo `../android`.

## Qué hay

Chat con modelos GGUF en el teléfono, compañeros (Pals), modo de voz, historial
y ajustes de generación, en español por defecto.

## Red

- Ningún puerto abierto.
- Una puerta en JavaScript (`src/net/`) y otra nativa
  (`android/app/src/main/java/com/zirakusa/arka/red/`). Solo dejan leer de
  Hugging Face y sus servidores de descarga, por HTTPS, comprobando cada
  redirección, y después de que la persona abra el buscador de modelos o pida
  una descarga. En la compilación de desarrollo la nativa no se instala: Metro
  la necesita abierta.
- El Markdown no carga imágenes remotas y las vistas HTML no tienen red
  (`patches/`).
- Los servidores remotos de PocketPal siguen en el código, sin entrada en la
  interfaz y cerrados por la puerta.

## Compilar

JDK 21, Node 22, Android SDK con NDK 27.3.13750724 y CMake 3.22.1.

```sh
cd arka2
yarn install --frozen-lockfile
cd android
ANDROID_HOME=/ruta/al/sdk ./gradlew :app:assembleRelease --max-workers=2
```

Si Maven Central limita la IP (404 intermitentes y luego un conflicto de
capacidad `gradle813`), añade `-I gradle/central-espejo.init.gradle`.

Se firma con la clave de `~/.android/debug.keystore`, la misma que Arka 1.x.

## Comprobar

```sh
yarn lint && yarn typecheck && yarn l10n:validate
yarn test --maxWorkers=2
yarn licenses:generate --check
(cd android && ./gradlew :app:testDebugUnitTest)
node scripts/analizar-apk.js android/app/build/outputs/apk/release/app-release.apk
```
