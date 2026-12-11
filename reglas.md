# Reglas de formatos del motor de audio (GOSBIN)

Vigentes desde dic 2026. Detalle y fases en `motor-de-audio/FUTURO.md` §8.

1. **Solo `.mmpt2` (música) y `.mmpt5` (vídeo).** El motor, la app (Arka y las apps de la familia) y
   `mmpt-core` nunca leen, escriben ni combinan formatos ajenos: AAC, FLAC, WAV, MP3, MP4, MKV, Opus,
   Vorbis ni ningún otro contenedor o códec.
2. **Todo formato ajeno vive en `convertidor/`.** Es el único lugar que lee formatos ajenos y los traduce
   a `.mmpt2` o `.mmpt5`. Es también el único que exporta a MP3, MP4 o FLAC, y solo para compartir.
3. **Mismo criterio para contenedores, formatos y diseños.** De ellos se toman ideas, escritas de nuevo
   dentro del motor.
4. **Código de terceros solo con licencia permisiva.** Se copia o se porta solo si la licencia lo permite
   (MIT, Apache-2.0, BSD, ISC, Zlib, Unlicense), con su aviso de copyright. Código GPL, LGPL, MPL o sin
   licencia clara no se copia ni se traduce; de ahí solo se toma la idea.
5. **Dependencias de terceros solo en `convertidor/`.** Se usan sin modificar, con su licencia y sus
   avisos dentro de esa carpeta (`convertidor/LICENCIAS.md`, `convertidor/THIRD_PARTY/`).
6. **Pruebas con ffmpeg solo como oráculo.** Nunca en tiempo de ejecución ni dentro de la app.

Estado (fase 2 hecha): el motor cumple la regla 1. Los lectores de WAV y FLAC ya están en `convertidor/`; `mmpt-core` no lee ningún formato ajeno.
