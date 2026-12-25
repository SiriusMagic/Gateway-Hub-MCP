# Arka 2.0 (en construcción)

Versión interna 2.0.0-a5: compila y pasa sus pruebas automáticas, pero **no se
ha comprobado en un teléfono** y no está lista para publicarse. La aplicación
publicada sigue siendo `../android` (1.1.2).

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
- **Ajustes › Arka**: apps conectadas, frases, memoria, salida a internet,
  tareas, seguridad y lo que viene de la versión anterior.
- **Tu Workflow**: un servidor propio de la persona, apagado de fábrica.
- **Desde otras apps**: «Compartir con», «Hablar con Arka» en los ajustes
  rápidos, atajos del icono, textos para Notas y transcripciones para Grabadora.
- **Al actualizar desde 1.1.2**: copia los chats y trae los modelos que entiende.

La interfaz está completa en español y en inglés. En los demás idiomas, lo
propio de Arka sale en inglés.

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
