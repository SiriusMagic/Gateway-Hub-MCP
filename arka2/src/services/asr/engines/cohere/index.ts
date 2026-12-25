import type {TranscribeOptions, WhisperContext} from 'whisper.rn';

import nativa from '../../../../specs/NativeArkaCohere';

/** Lo que el motor de voz usa de un modelo cargado. */
export type ContextoDeVoz = Pick<WhisperContext, 'release'> & {
  transcribeData(
    audio: string,
    opciones?: TranscribeOptions,
  ): ReturnType<WhisperContext['transcribeData']>;
};

/**
 * Cohere Transcribe 2.0 con la forma de un contexto de Whisper, para que el
 * motor trate los dos igual: uno a la vez, y la persona antes que otras apps.
 * No dice qué idioma oyó, y no usa el texto anterior.
 */
export async function abrirCohere(
  decoder: string,
  encoder: string,
): Promise<ContextoDeVoz> {
  if (!nativa) {
    throw new Error('Cohere no está en esta compilación');
  }
  const cohere = nativa;
  await cohere.cargar(decoder, encoder);
  return {
    transcribeData: (audio, opciones) => {
      const idioma = opciones?.language ?? 'auto';
      return {
        stop: async () => cohere.parar(),
        promise: cohere
          .transcribir(audio, idioma === 'auto' ? '' : idioma)
          .then(json => {
            const trozos: Array<[number, number, string]> = json
              ? JSON.parse(json)
              : [];
            return {
              result: trozos.map(([, , texto]) => texto).join(' '),
              language: '',
              // Whisper los da en centésimas de segundo.
              segments: trozos.map(([de, a, text]) => ({
                text,
                t0: de / 10,
                t1: a / 10,
              })),
              isAborted: !json,
            };
          }),
      };
    },
    release: () => cohere.soltar(),
  };
}
