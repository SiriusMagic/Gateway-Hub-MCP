# Licencias

- Arka 2 parte de PocketPal 1.25.1, con licencia MIT: `LICENSE-POCKETPAL`.
- Los textos completos de las bibliotecas, el código nativo, las fuentes y las
  listas de palabras BIP-0039 se ven en la aplicación, en Acerca de › Licencias.
  Son 209 entradas en `src/assets/licenses/packages.json`. El modelo de voz
  Phonon tiene además sus propios avisos (`phononThirdPartyNotices.json`).
- `yarn licenses:generate` rehace esa lista a partir de las dependencias y de
  `scripts/native-licenses.json`. Con `--check` falla si no está al día.
- Los modelos no vienen dentro de Arka. Cada uno tiene la licencia de quien lo
  publica, que se ve en su página de Hugging Face.
