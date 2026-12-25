# Arka: reglas para agentes

Las reglas son las de `AGENTS.md`: léelo primero. Resumen:

- **`arka2/`** es la app (`arka2/AGENTS.md`, `arka2/ARQUITECTURA.md`). **`worker/`** es un ejemplo opcional que Arka no usa.
- Arka 1.1.2 (`android/`) ya no está en el árbol: commit `9fe217e`. No la traigas de vuelta.
- Pruebas: las de «Comprobar» en `arka2/README.md`, y `cd worker && npm test`. Nunca desactives ni saltes una.
- El APK publicado es `arka2/android/Arka-<versión>.apk`: fichero normal de git, no LFS, y menos de 100 MB.
- No publiques el Worker ni cambies su `name`: la nube del propietario solo la toca el propietario.
