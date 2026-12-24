# Reglas para agentes

- `yarn lint`, `yarn typecheck`, `yarn test` y `:app:testDebugUnitTest` deben
  pasar. No desactives ni saltes pruebas.
- Todo lo que salga a internet pasa por `src/net/` o por `red/NetGate.kt`.
  `src/net/__tests__/guardia.test.ts` falla si no. Nada abre un puerto.
- Cada texto nuevo va en `src/locales/en.json` y `es.json`.
- Al cambiar dependencias: `yarn licenses:generate`.
- Los cambios en bibliotecas van en `patches/` (patch-package).
- Solo el icono es una actividad exportada.
