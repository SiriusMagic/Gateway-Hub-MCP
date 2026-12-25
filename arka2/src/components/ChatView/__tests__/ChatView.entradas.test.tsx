import {AppState} from 'react-native';
import {runInAction} from 'mobx';

import {user} from '../../../../jest/fixtures';
import {act, render} from '../../../../jest/test-utils';
import {entradas} from '../../../arka/entradas';
import {chatSessionStore, modelStore} from '../../../store';
import {ChatView} from '../ChatView';

const llega = (entrada: NonNullable<typeof entradas.pendiente>) =>
  act(async () => {
    runInAction(() => {
      entradas.pendiente = entrada;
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
});
