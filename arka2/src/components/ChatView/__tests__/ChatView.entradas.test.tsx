import {AppState} from 'react-native';
import {runInAction} from 'mobx';

import {user} from '../../../../jest/fixtures';
import {act, fireEvent, render} from '../../../../jest/test-utils';
import {entradas} from '../../../arka/entradas';
import {l10n} from '../../../locales';
import {chatSessionStore, modelStore} from '../../../store';
import type {EntradaDeFuera} from '../../../specs/NativeArkaEntradas';
import {ChatView} from '../ChatView';

const llega = (entrada: Partial<EntradaDeFuera>) =>
  act(async () => {
    runInAction(() => {
      entradas.pendiente = {
        tipo: 'compartido',
        texto: '',
        imagenes: [],
        cortado: false,
        sinLeer: 0,
        ...entrada,
      };
    });
  });

describe('ChatView: entradas de fuera', () => {
  const enviar = jest.fn();
  const voz = jest.fn();
  // El almacén de las pruebas no avisa de que cambió el chat: se vuelve a pintar.
  const vista = () => (
    <ChatView
      messages={[]}
      onSendPress={enviar}
      onVoiceModePress={voz}
      user={user}
    />
  );
  const monta = () =>
    render(vista(), {
      withNavigation: true,
      withSafeArea: true,
      withBottomSheetProvider: true,
    });

  beforeEach(() => {
    jest.clearAllMocks();
    runInAction(() => {
      chatSessionStore.activeSessionId = null as any;
      modelStore.isContextLoading = false;
    });
    AppState.currentState = 'active';
    entradas.atender();
  });

  it('«Hablar» abre el modo voz una vez, cuando el modelo ha cargado', async () => {
    runInAction(() => {
      modelStore.isContextLoading = true;
    });
    monta();
    await llega({tipo: 'hablar'});
    expect(voz).not.toHaveBeenCalled();
    await act(async () => {
      runInAction(() => {
        modelStore.isContextLoading = false;
      });
    });
    expect(voz).toHaveBeenCalledTimes(1);
    expect(entradas.pendiente).toBeUndefined();
    expect(enviar).not.toHaveBeenCalled();
  });

  it('no enciende el micrófono si la persona ya no está en Arka', async () => {
    monta();
    AppState.currentState = 'background';
    await llega({tipo: 'hablar'});
    expect(voz).not.toHaveBeenCalled();
  });

  it('«Chat nuevo» deja el chat abierto y espera al nuevo', async () => {
    runInAction(() => {
      chatSessionStore.activeSessionId = 'session-1';
    });
    const {rerender} = monta();
    await llega({tipo: 'nuevo'});
    expect(chatSessionStore.resetActiveSession).toHaveBeenCalledTimes(1);
    expect(entradas.pendiente?.tipo).toBe('nuevo');
    chatSessionStore.activeSessionId = null as any;
    await act(async () => rerender(vista()));
    expect(entradas.pendiente).toBeUndefined();
    expect(voz).not.toHaveBeenCalled();
    expect(enviar).not.toHaveBeenCalled();
  });

  it('lo dicho al panel del asistente va a la caja, sin enviarse', async () => {
    const u = monta();
    await llega({tipo: 'dicho', texto: 'explícame la fotosíntesis'});
    expect(u.getByTestId('chat-input').props.value).toBe(
      'explícame la fotosíntesis',
    );
    expect(enviar).not.toHaveBeenCalled();
    expect(voz).not.toHaveBeenCalled();
    // Es de la persona: al enviarlo puede ser una orden.
    expect(chatSessionStore.marcarSoloModelo).not.toHaveBeenCalledWith(
      null,
      true,
    );
    expect(entradas.pendiente).toBeUndefined();
  });

  it('las páginas no las atiende la caja', async () => {
    const u = monta();
    await llega({tipo: 'pagina', texto: 'memoria'});
    expect(u.getByTestId('chat-input').props.value).toBe('');
    expect(entradas.pendiente?.tipo).toBe('pagina');
  });

  describe('«Compartir con»', () => {
    const caja = (u: ReturnType<typeof monta>) => u.getByTestId('chat-input');

    it('rellena la caja y no envía nada', async () => {
      const u = monta();
      await llega({texto: 'llama a Ana'});
      expect(caja(u).props.value).toBe('llama a Ana');
      expect(chatSessionStore.marcarSoloModelo).toHaveBeenLastCalledWith(
        null,
        true,
      );
      expect(enviar).not.toHaveBeenCalled();
      expect(voz).not.toHaveBeenCalled();
    });

    it('va detrás de lo que la persona ya había escrito, y con un límite', async () => {
      const u = monta();
      fireEvent.changeText(caja(u), 'mío');
      await llega({texto: 'ajeno'});
      expect(caja(u).props.value).toBe('mío\n\najeno');
      for (let i = 0; i < 5; i++) {
        await llega({texto: 'x'.repeat(20_000)});
      }
      expect(caja(u).props.value).toHaveLength(20_000);
      expect(caja(u).props.value.startsWith('mío\n\najeno')).toBe(true);
      expect(u.getByText(l10n.en.arka.shared.cut)).toBeTruthy();
    });

    it('vaciar la caja quita la marca; escribir encima, no', async () => {
      const u = monta();
      await llega({texto: 'pon música'});
      jest.mocked(chatSessionStore.marcarSoloModelo).mockClear();
      fireEvent.changeText(caja(u), 'pon música de Queen');
      expect(chatSessionStore.marcarSoloModelo).not.toHaveBeenCalled();
      fireEvent.changeText(caja(u), '');
      expect(chatSessionStore.marcarSoloModelo).toHaveBeenCalledWith(
        null,
        false,
      );
    });

    it('con la caja marcada, se avisa y el mensaje va solo al modelo', async () => {
      (chatSessionStore as any).cajaSoloModelo = true;
      runInAction(() => {
        modelStore.activeModelId = modelStore.models[0].id;
      });
      try {
        const u = monta();
        await llega({texto: 'pon música'});
        expect(u.getByTestId('aviso-compartido')).toBeTruthy();
        await act(async () => {
          fireEvent.press(u.getByTestId('send-button'));
        });
        expect(enviar).toHaveBeenCalledWith(
          expect.objectContaining({
            text: 'pon música',
            metadata: {soloModelo: true},
          }),
        );
      } finally {
        (chatSessionStore as any).cajaSoloModelo = false;
        runInAction(() => {
          modelStore.activeModelId = undefined;
        });
      }
    });
  });
});
