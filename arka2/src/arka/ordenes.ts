/**
 * Las órdenes en el chat. Lo que la persona escribe o dice pasa primero por
 * Arka, dentro del teléfono; si es una orden, Arka la hace y contesta, sin
 * modelo y sin internet. Lo que no lo es sigue al modelo como siempre.
 *
 * Por aquí solo pasa texto de la persona: nunca el que escribe el modelo.
 */
import {PermissionsAndroid, type Permission} from 'react-native';

import nativa, {type RespuestaArka} from '../specs/NativeArkaBrain';
import {chatSessionStore, ttsStore, uiStore} from '../store';
import type {DatosDeArka, EstadoDeOrden} from '../utils/arka';
import {assistant, user} from '../utils/chat';
import {randId} from '../utils';
import type {MessageType} from '../utils/types';

/** Lo que tarda como mucho en saberse si algo es una orden; si no, al modelo. */
const ESPERA_MAXIMA_MS = 3000;

/**
 * `prueba`, `modelos`, las de Código y las de revisar apps son pantallas suyas;
 * las demás, de Ajustes › Arka. `codigo_nuevo` y `revisar_app` llevan lo dicho.
 * `servidor_usar` y `servidor_dejar` cambian quién contesta y no solo enseñan.
 */
export const PAGINAS_DE_ARKA = [
  'prueba',
  'modelos',
  'memoria',
  'salida',
  'seguridad',
  'tareas',
  'asistente',
  'codigo',
  'codigo_nuevo',
  'revisar',
  'revisar_app',
  'servidor',
  'servidor_usar',
  'servidor_dejar',
] as const;
export type PaginaDeArka = (typeof PAGINAS_DE_ARKA)[number];

interface Opciones {
  porVoz?: boolean;
  /** La fila de la respuesta ya existe (la espera el modo voz). */
  alCrear?: (id: string) => void;
  abrirPagina?: (pagina: PaginaDeArka, dicho?: string) => void;
  /** Si Arka se cae a medias. */
  textoDeError: string;
}

/** Hay Arka y la persona no ha apagado las órdenes en el chat. */
export const hayOrdenes = (): boolean => !!nativa && uiStore.ordenesEnChat;

/** Lo que estuviera a medias («¿Llamo a Ana?») deja de esperar respuesta. */
export const olvidarOrdenes = (): void => nativa?.olvidar();

/** El idioma en que contesta Arka. Las órdenes se entienden en español. */
export const ponerIdioma = (codigo: string): void => nativa?.idioma(codigo);

const chatActual = () => chatSessionStore.activeSessionId ?? '';

/** Si este texto de la persona es una orden. Ante cualquier fallo, no lo es. */
export const esOrden = async (
  message: Pick<MessageType.PartialText, 'text' | 'imageUris' | 'metadata'>,
): Promise<boolean> => {
  if (!nativa || !hayOrdenes()) {
    return false;
  }
  if (message.imageUris?.length || message.metadata?.soloModelo) {
    olvidarOrdenes();
    return false;
  }
  let reloj: ReturnType<typeof setTimeout> | undefined;
  try {
    return await Promise.race([
      nativa.entiende(message.text, chatActual()),
      new Promise<boolean>(resolve => {
        reloj = setTimeout(() => resolve(false), ESPERA_MAXIMA_MS);
      }),
    ]);
  } catch (e) {
    console.warn('[arka] no se pudo leer la orden:', e);
    return false;
  } finally {
    clearTimeout(reloj);
  }
};

/** Dónde está la fila de cada respuesta, por si Arka la corrige después. */
const filas = new Map<string, {fila: string; sesion: string}>();
const FILAS_MAX = 100;

const datos = (r: RespuestaArka): DatosDeArka => ({
  id: r.id,
  app: r.app,
  estado: r.estado as EstadoDeOrden,
});

const corregir = async (r: RespuestaArka) => {
  const donde = filas.get(r.reemplaza);
  if (!donde) {
    return;
  }
  filas.delete(r.reemplaza);
  filas.set(r.id, donde);
  await chatSessionStore.updateMessage(donde.fila, donde.sesion, {
    text: r.texto,
    metadata: {arka: datos(r)},
  });
};

const escribir = async (
  sesion: string,
  respuestas: RespuestaArka[],
): Promise<string[]> => {
  const ids: string[] = [];
  for (const r of respuestas) {
    if (r.reemplaza) {
      await corregir(r);
      continue;
    }
    const fila: MessageType.Text = {
      author: assistant,
      createdAt: Date.now(),
      id: randId(),
      text: r.texto,
      type: 'text',
      metadata: {copyable: true, arka: datos(r)},
    };
    await chatSessionStore.addMessageToSession(sesion, fila);
    filas.set(r.id, {fila: fila.id, sesion});
    if (filas.size > FILAS_MAX) {
      filas.delete(filas.keys().next().value as string);
    }
    ids.push(fila.id);
  }
  return ids;
};

const decir = (id: string, texto: string) => {
  try {
    ttsStore.onAssistantMessageStart(id);
    ttsStore.onAssistantMessageChunk(id, texto);
    ttsStore.onAssistantMessageComplete(id, texto, {hadReasoning: false});
  } catch (e) {
    console.warn('[arka] no se pudo leer en voz alta:', e);
  }
};

/** Los permisos que se piden con una ventana; el del brillo es una página que abre Arka. */
const SE_PIDEN: string[] = [
  PermissionsAndroid.PERMISSIONS.CALL_PHONE,
  PermissionsAndroid.PERMISSIONS.READ_CONTACTS,
  PermissionsAndroid.PERMISSIONS.ANSWER_PHONE_CALLS,
];

const pedirPermiso = async (
  sesion: string,
  permiso: string,
): Promise<RespuestaArka[]> => {
  if (!nativa || !SE_PIDEN.includes(permiso)) {
    return [];
  }
  const dijo = await PermissionsAndroid.request(permiso as Permission);
  return nativa.reanudar(dijo === PermissionsAndroid.RESULTS.GRANTED, sesion);
};

let escuchando = false;
const escuchar = () => {
  if (!nativa || escuchando) {
    return;
  }
  escuchando = true;
  nativa.onCorreccion(r => {
    corregir(r).catch(e => console.warn('[arka] corrección:', e));
  });
};

/** Hace la orden y deja en el chat lo dicho y lo contestado. */
export const atenderOrden = async (
  message: Pick<MessageType.PartialText, 'text'>,
  {porVoz = false, alCrear, abrirPagina, textoDeError}: Opciones,
): Promise<void> => {
  if (!nativa) {
    return;
  }
  escuchar();
  await chatSessionStore.addMessageToCurrentSession({
    author: user,
    createdAt: Date.now(),
    id: '',
    text: message.text,
    type: 'text',
    metadata: {copyable: true, arka: {}, ...(porVoz ? {spoken: true} : {})},
  });
  // La respuesta va al chat donde se pidió, aunque la persona ya esté en otro.
  const sesion = chatActual();
  let respuestas: RespuestaArka[];
  try {
    respuestas = await nativa.atender(message.text, porVoz, sesion);
    if (respuestas.length === 0) {
      throw new Error('sin respuesta');
    }
  } catch (e) {
    console.warn('[arka] la orden falló:', e);
    respuestas = [
      {
        id: randId(),
        texto: textoDeError,
        app: '',
        estado: 'fallo',
        pide: '',
        pagina: '',
        reemplaza: '',
      },
    ];
  }
  const [primera] = await escribir(sesion, respuestas);
  alCrear?.(primera);
  decir(primera, respuestas.map(r => r.texto).join('\n'));

  const pagina = respuestas.find(r => r.pagina)?.pagina;
  if (pagina) {
    abrirPagina?.(pagina as PaginaDeArka, message.text);
  }
  // Un permiso puede llevar a otro: primero los contactos y luego la llamada.
  let pide = respuestas[respuestas.length - 1].pide;
  while (pide) {
    try {
      const nuevas = await pedirPermiso(sesion, pide);
      await escribir(sesion, nuevas);
      const siguiente = nuevas[nuevas.length - 1]?.pide ?? '';
      pide = siguiente === pide ? '' : siguiente;
    } catch (e) {
      console.warn('[arka] permiso:', e);
      pide = '';
    }
  }
};

export const mcpLocal = async (): Promise<boolean> =>
  (await nativa?.mcpLocal()) ?? false;

export const ponerMcpLocal = (encendido: boolean): void =>
  nativa?.ponerMcpLocal(encendido);

/** Hay parte nativa de Arka (en iOS y en las pruebas no). */
export const hayArka = (): boolean => !!nativa;
