import {act, renderHook} from '@testing-library/react-native';
import {PermissionsAndroid} from 'react-native';

import {useChatSession} from '../../hooks/useChatSession';
import * as puerta from '../../net/puerta';
import nativaReal, {type RespuestaArka} from '../../specs/NativeArkaBrain';
import {chatSessionStore, modelStore, ttsStore, uiStore} from '../../store';
import {assistant, user} from '../../utils/chat';

jest.mock('../../specs/NativeArkaBrain', () => ({
  __esModule: true,
  default: {
    entiende: jest.fn(),
    atender: jest.fn(),
    reanudar: jest.fn(),
    olvidar: jest.fn(),
    mcpLocal: jest.fn(),
    ponerMcpLocal: jest.fn(),
    onCorreccion: jest.fn(),
  },
}));

const nativa = nativaReal as unknown as Record<
  | 'entiende'
  | 'atender'
  | 'reanudar'
  | 'olvidar'
  | 'mcpLocal'
  | 'ponerMcpLocal'
  | 'onCorreccion',
  jest.Mock
>;
const tienda = chatSessionStore as unknown as Record<string, jest.Mock>;

const respuesta = (r: Partial<RespuestaArka> = {}): RespuestaArka => ({
  id: 'r1',
  texto: 'Alarma a las 7:00.',
  app: 'Reloj',
  estado: 'hecho',
  pide: '',
  pagina: '',
  reemplaza: '',
  ...r,
});

let n = 0;
const filas = () =>
  tienda.addMessageToSession.mock.calls.map(([sesion, fila]) => ({
    sesion,
    ...fila,
  }));
/** La que Arka usa para corregir: se apunta una sola vez en toda la app. */
let corrige: (r: RespuestaArka) => void;

const montar = (abrirPagina?: jest.Mock) =>
  renderHook(() =>
    useChatSession({current: null}, user, assistant, abrirPagina),
  ).result;

const mandar = async (
  result: ReturnType<typeof montar>,
  text: string,
  extra = {},
  opts = {},
) => {
  await act(async () => {
    await result.current.handleSendPress({text, type: 'text', ...extra}, opts);
  });
};

describe('órdenes de Arka en el chat', () => {
  let pedir: jest.SpyInstance;
  beforeEach(() => {
    jest.clearAllMocks();
    uiStore.ordenesEnChat = true;
    chatSessionStore.activeSessionId = 'chat-1';
    modelStore.activeModelId = undefined;
    nativa.entiende.mockResolvedValue(true);
    nativa.atender.mockResolvedValue([respuesta()]);
    nativa.reanudar.mockResolvedValue([]);
    nativa.onCorreccion.mockImplementation(f => {
      corrige = f;
    });
    tienda.addMessageToSession.mockImplementation(async (_s, fila) => {
      fila.id = `fila-${++n}`;
    });
    pedir = jest.spyOn(PermissionsAndroid, 'request');
  });
  afterEach(() => pedir.mockRestore());

  it('sin modelo cargado y sin abrir la red, hace la orden y contesta Arka', async () => {
    // Las pruebas corren con la puerta abierta (jest/setupFilesAfterEnv): lo
    // que se mira es que nadie la abra ni salga por ella.
    const abre = [
      jest.spyOn(puerta, 'abrirPermiso'),
      jest.spyOn(puerta, 'conPermiso'),
      jest.spyOn(puerta, 'comprobarSalida'),
    ];
    await mandar(montar(), 'pon una alarma a las 7');

    expect(nativa.atender).toHaveBeenCalledWith(
      'pon una alarma a las 7',
      false,
      'chat-1',
    );
    expect(tienda.addMessageToCurrentSession).toHaveBeenCalledTimes(1);
    expect(tienda.addMessageToCurrentSession.mock.calls[0][0]).toMatchObject({
      text: 'pon una alarma a las 7',
      author: user,
      metadata: {arka: {}},
    });
    expect(filas()).toEqual([
      expect.objectContaining({
        sesion: 'chat-1',
        text: 'Alarma a las 7:00.',
        author: assistant,
        metadata: {
          copyable: true,
          arka: {id: 'r1', app: 'Reloj', estado: 'hecho'},
        },
      }),
    ]);
    expect(modelStore.acquireGeneration).not.toHaveBeenCalled();
    abre.forEach(f => {
      expect(f).not.toHaveBeenCalled();
      f.mockRestore();
    });
  });

  it('una orden durante una generación no la para', async () => {
    const parar = tienda.setIsStopping;
    Object.defineProperty(modelStore, 'isGenerationBusy', {
      get: () => true,
      configurable: true,
    });
    try {
      await mandar(montar(), 'enciende la linterna');
    } finally {
      delete (modelStore as any).isGenerationBusy;
    }
    expect(filas()).toHaveLength(1);
    expect(parar).not.toHaveBeenCalled();
    expect(modelStore.acquireGeneration).not.toHaveBeenCalled();
  });

  it('lo que no es una orden va al modelo como siempre', async () => {
    nativa.entiende.mockResolvedValue(false);
    await mandar(montar(), 'explícame la fotosíntesis');
    expect(nativa.atender).not.toHaveBeenCalled();
    expect(modelStore.acquireGeneration).toHaveBeenCalledTimes(1);
  });

  it('con el interruptor apagado no se le pregunta a Arka', async () => {
    uiStore.ordenesEnChat = false;
    await mandar(montar(), 'pon una alarma a las 7');
    expect(nativa.entiende).not.toHaveBeenCalled();
    expect(modelStore.acquireGeneration).toHaveBeenCalledTimes(1);
  });

  it('con una imagen, o al elegir otro modelo, va al modelo y se olvida la pregunta abierta', async () => {
    const chat = montar();
    await mandar(chat, 'sí', {imageUris: ['file:///a.jpg']});
    await mandar(chat, 'sí', {metadata: {soloModelo: true}});
    expect(nativa.entiende).not.toHaveBeenCalled();
    expect(nativa.olvidar).toHaveBeenCalledTimes(2);
    expect(modelStore.acquireGeneration).toHaveBeenCalledTimes(2);
  });

  it('lo compartido desde otra app conserva su marca al guardarse y al volver a la caja', async () => {
    const compartido = {metadata: {soloModelo: true}};
    modelStore.context = {id: 1} as any;
    (modelStore.acquireGeneration as jest.Mock).mockResolvedValueOnce({
      engine: {completion: async () => ({text: 'x', content: 'x'})},
      signal: new AbortController().signal,
      abort: jest.fn(),
      end: jest.fn(),
    });
    try {
      await mandar(montar(), 'llama a Ana', compartido);
    } finally {
      modelStore.context = undefined;
    }
    const [guardado] = tienda.addMessageToCurrentSession.mock.calls[0];
    expect(guardado.text).toBe('llama a Ana');
    expect(guardado.metadata.soloModelo).toBe(true);

    // La persona cambia de chat mientras espera al modelo.
    const antes = chatSessionStore.activeSessionId;
    (modelStore.acquireGeneration as jest.Mock).mockImplementationOnce(
      async () => {
        chatSessionStore.activeSessionId = 'otro';
        return {end: jest.fn()};
      },
    );
    await mandar(montar(), 'llama a Ana', compartido);
    chatSessionStore.activeSessionId = antes;
    expect(tienda.restoreUnsentText).toHaveBeenCalledWith(antes, 'llama a Ana');
    expect(tienda.marcarSoloModelo).toHaveBeenCalledWith(antes, true);
    expect(nativa.entiende).not.toHaveBeenCalled();
  });

  it('si Arka falla o tarda al leer la orden, va al modelo', async () => {
    const avisos = jest.spyOn(console, 'warn').mockImplementation(() => {});
    nativa.entiende.mockRejectedValueOnce(new Error('roto'));
    await mandar(montar(), 'pon música');
    expect(modelStore.acquireGeneration).toHaveBeenCalledTimes(1);

    jest.useFakeTimers();
    try {
      nativa.entiende.mockReturnValueOnce(new Promise(() => {}));
      const chat = montar();
      await act(async () => {
        const p = chat.current.handleSendPress({text: 'x', type: 'text'});
        await jest.advanceTimersByTimeAsync(3000);
        await p;
      });
    } finally {
      jest.useRealTimers();
    }
    expect(modelStore.acquireGeneration).toHaveBeenCalledTimes(2);
    expect(nativa.atender).not.toHaveBeenCalled();
    avisos.mockRestore();
  });

  it('si la orden se cae a medias, queda como fallo', async () => {
    const avisos = jest.spyOn(console, 'warn').mockImplementation(() => {});
    nativa.atender.mockRejectedValue(new Error('roto'));
    await mandar(montar(), 'pon música');
    expect(filas()).toHaveLength(1);
    expect(filas()[0].metadata.arka.estado).toBe('fallo');
    expect(modelStore.acquireGeneration).not.toHaveBeenCalled();
    avisos.mockRestore();
  });

  it('si la persona cambia de chat mientras se lee, no se hace nada y su texto vuelve', async () => {
    nativa.entiende.mockImplementation(async () => {
      chatSessionStore.activeSessionId = 'chat-2';
      return true;
    });
    await mandar(montar(), 'llama a Ana');
    expect(nativa.atender).not.toHaveBeenCalled();
    expect(tienda.restoreUnsentText).toHaveBeenCalledWith(
      'chat-1',
      'llama a Ana',
    );
  });

  it('si la persona pulsa Detener mientras se lee, no se hace', async () => {
    const chat = montar();
    nativa.entiende.mockImplementation(async () => {
      chat.current.handleStopPress();
      return true;
    });
    await mandar(chat, 'llama a Ana');
    expect(nativa.atender).not.toHaveBeenCalled();
  });

  it('la respuesta va al chat donde se pidió', async () => {
    nativa.atender.mockImplementation(async () => {
      chatSessionStore.activeSessionId = 'chat-2';
      return [respuesta()];
    });
    await mandar(montar(), 'pon una alarma a las 7');
    expect(filas()[0].sesion).toBe('chat-1');
  });

  it('pide el permiso de llamar y corrige la misma fila', async () => {
    nativa.atender.mockResolvedValue([
      respuesta({
        id: 'p1',
        estado: 'permiso',
        pide: PermissionsAndroid.PERMISSIONS.CALL_PHONE,
      }),
    ]);
    nativa.reanudar.mockResolvedValue([
      respuesta({id: 'p2', texto: 'Llamando a Ana.', reemplaza: 'p1'}),
    ]);
    pedir.mockResolvedValue(PermissionsAndroid.RESULTS.GRANTED);
    await mandar(montar(), 'sí');
    expect(nativa.reanudar).toHaveBeenCalledWith(true, 'chat-1');
    expect(filas()).toHaveLength(1);
    expect(tienda.updateMessage).toHaveBeenCalledWith(filas()[0].id, 'chat-1', {
      text: 'Llamando a Ana.',
      metadata: {arka: {id: 'p2', app: 'Reloj', estado: 'hecho'}},
    });
  });

  it('sin el permiso, se lo dice a Arka y nada queda como hecho', async () => {
    nativa.atender.mockResolvedValue([
      respuesta({
        estado: 'permiso',
        pide: PermissionsAndroid.PERMISSIONS.READ_CONTACTS,
      }),
    ]);
    pedir.mockResolvedValue(PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN);
    await mandar(montar(), 'llama a Ana');
    expect(nativa.reanudar).toHaveBeenCalledWith(false, 'chat-1');
    expect(filas().map(f => f.metadata.arka.estado)).toEqual(['permiso']);
    expect(tienda.updateMessage).not.toHaveBeenCalled();
  });

  it('el permiso del brillo no se pide con una ventana', async () => {
    nativa.atender.mockResolvedValue([
      respuesta({estado: 'permiso', pide: 'android.permission.WRITE_SETTINGS'}),
    ]);
    await mandar(montar(), 'baja el brillo');
    expect(pedir).not.toHaveBeenCalled();
  });

  it('la música que no sonó se corrige después', async () => {
    nativa.atender.mockResolvedValue([respuesta({id: 'm1', app: 'Stone'})]);
    await mandar(montar(), 'pon música');
    await act(async () => {
      corrige(
        respuesta({
          id: 'm1',
          estado: 'fallo',
          texto: 'No sonó',
          reemplaza: 'm1',
        }),
      );
    });
    expect(tienda.updateMessage).toHaveBeenCalledWith(
      filas()[0].id,
      'chat-1',
      expect.objectContaining({
        text: 'No sonó',
        metadata: {arka: expect.objectContaining({estado: 'fallo'})},
      }),
    );
  });

  it('en modo voz da la fila de la respuesta y la lee', async () => {
    nativa.atender.mockResolvedValue([
      respuesta(),
      respuesta({id: 'r2', texto: 'Son las 9:05.', app: ''}),
    ]);
    const onTurnCreated = jest.fn();
    await mandar(montar(), 'pon una alarma', {}, {spoken: true, onTurnCreated});
    expect(nativa.atender.mock.calls[0][1]).toBe(true);
    const [primera] = filas();
    expect(onTurnCreated).toHaveBeenCalledWith(primera.id);
    expect(ttsStore.onAssistantMessageStart).toHaveBeenCalledWith(primera.id);
    expect(ttsStore.onAssistantMessageComplete).toHaveBeenCalledWith(
      primera.id,
      'Alarma a las 7:00.\nSon las 9:05.',
      {hadReasoning: false},
    );
  });

  it('abre la página que pide la orden', async () => {
    nativa.atender.mockResolvedValue([respuesta({pagina: 'modelos'})]);
    const abrir = jest.fn();
    await mandar(montar(abrir), 'ajustes del modelo');
    expect(abrir).toHaveBeenCalledWith('modelos', 'ajustes del modelo');
  });
});
