/**
 * Los chats de Arka 1.1.2 pasan al historial. Una sola vez: cada uno entra
 * entero, con un identificador que no cambia, así que tras un corte se sigue sin
 * repetir ninguno. El fichero antiguo no se toca.
 *
 * Son texto: repetir o editar un mensaje antiguo va al modelo, nunca a Arka
 * como orden (`soloModelo`).
 */
import nativa from '../specs/NativeArkaMigracion';
import {chatSessionRepository} from '../repositories/ChatSessionRepository';
import {assistant, user} from '../utils/chat';

type Mensaje = {
  de: 'persona' | 'arka' | 'modelo';
  texto: string;
  /** Una orden que hizo Arka: el modelo no la ve. */
  deArka?: boolean;
  voz?: boolean;
  razona?: string;
  modelo?: string;
  app?: string;
  fallo?: boolean;
};
export type ChatAntiguo = {
  id: string;
  titulo: string;
  cuando: number;
  /** Contestó un servidor que añadió la persona. */
  aviso: string;
  mensajes: Mensaje[];
};
type Pagina = {
  hecho: boolean;
  chats: ChatAntiguo[];
  sigue: number;
  danados: number;
};

type Fila = Parameters<
  typeof chatSessionRepository.importarSesion
>[0]['mensajes'][number];

const fila = (chat: string, m: Mensaje, i: number): Fila => {
  if (m.de === 'persona') {
    return {
      autor: user.id,
      type: 'text',
      text: m.texto,
      metadata: {
        copyable: true,
        soloModelo: true,
        ...(m.deArka ? {arka: {}} : {}),
        ...(m.voz ? {spoken: true} : {}),
      },
    };
  }
  if (m.de === 'modelo') {
    return {
      autor: assistant.id,
      type: 'assistant_turn',
      metadata: {
        copyable: true,
        soloModelo: true,
        ...(m.modelo ? {modelName: m.modelo} : {}),
        steps: [
          {
            content: m.texto,
            ...(m.razona ? {reasoningContent: m.razona} : {}),
            partial: false,
          },
        ],
      },
    };
  }
  return {
    autor: assistant.id,
    type: 'text',
    text: m.texto,
    metadata: {
      copyable: true,
      soloModelo: true,
      arka: {
        id: `${chat}-${i}`,
        app: m.app ?? '',
        // Sin decir «hecho»: 1.1.2 no distinguía lo que quedó en pregunta.
        ...(m.fallo ? {estado: 'fallo'} : {}),
      },
    },
  };
};

export const copiarChatsAntiguos = async (): Promise<void> => {
  if (!nativa) {
    return;
  }
  try {
    let copiados = 0;
    let danados = 0;
    let desde = 0;
    while (desde >= 0) {
      const pagina: Pagina = JSON.parse(await nativa.chats(desde));
      if (pagina.hecho) {
        return;
      }
      for (const chat of pagina.chats) {
        const avisos: Mensaje[] = chat.aviso
          ? [{de: 'arka', texto: chat.aviso}]
          : [];
        await chatSessionRepository.importarSesion({
          id: chat.id,
          titulo: chat.titulo,
          cuando: chat.cuando,
          mensajes: [...avisos, ...chat.mensajes].map((m, i) =>
            fila(chat.id, m, i),
          ),
        });
        copiados++;
      }
      danados += pagina.danados;
      desde = pagina.sigue;
    }
    await nativa.chatsHechos(copiados, danados);
  } catch (e) {
    console.warn(
      '[arka] chats antiguos:',
      e instanceof Error ? e.name : 'fallo',
    );
  }
};
