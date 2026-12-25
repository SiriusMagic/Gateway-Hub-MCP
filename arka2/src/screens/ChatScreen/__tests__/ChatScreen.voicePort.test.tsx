import React from 'react';

import {runInAction} from 'mobx';
import {NavigationContext} from '@react-navigation/native';

import {act, render} from '../../../../jest/test-utils';
import {entradas} from '../../../arka/entradas';
import type {PaginaDeArka} from '../../../arka/ordenes';
import {chatSessionStore, palStore} from '../../../store';
import {ROUTES} from '../../../utils/navigationConstants';

import {ChatScreen} from '../ChatScreen';

const mockSend = jest.fn().mockResolvedValue(undefined);
const mockStop = jest.fn();
const mockEnd = jest.fn();
let mockPort: {
  send: (text: string, onTurnCreated: (id: string) => void) => Promise<void>;
  stop: () => void;
};

let mockAbrir: (pagina: PaginaDeArka, dicho?: string) => void;
const mockNavigate = jest.fn();

jest.mock('../../../hooks', () => ({
  ...jest.requireActual('../../../hooks'),
  useChatSession: (...args: any[]) => {
    mockAbrir = args[3];
    return {handleSendPress: mockSend, handleStopPress: mockStop};
  },
  useVoiceMode: ({port}: {port: typeof mockPort}) => {
    mockPort = port;
    return {
      requestEntry: jest.fn(),
      sheet: null,
      setupDone: jest.fn(),
      continueAnyway: jest.fn(),
      chooseSmallerModel: jest.fn(),
      dismissSheet: jest.fn(),
      tapCloud: jest.fn(),
      toggleMute: jest.fn(),
      end: mockEnd,
    };
  },
}));

jest.mock('../VideoPalScreen', () => ({
  VideoPalScreen: () => null,
}));

const renderScreen = () =>
  render(<ChatScreen />, {
    withNavigation: true,
    withBottomSheetProvider: true,
  });

describe('ChatScreen voice turn port', () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  it('sends a spoken turn through the chat send path and hands back its turn id', async () => {
    renderScreen();
    const onTurnCreated = jest.fn();

    await mockPort.send('What is the capital of France?', onTurnCreated);

    expect(mockSend).toHaveBeenCalledWith(
      {text: 'What is the capital of France?', type: 'text'},
      {spoken: true, onTurnCreated},
    );
  });

  it('el panel del asistente abre una página de Arka, y solo de las que hay', async () => {
    const abre = (texto: string) =>
      act(async () => {
        runInAction(() => {
          entradas.pendiente = {
            tipo: 'pagina',
            texto,
            imagenes: [],
            cortado: false,
            sinLeer: 0,
          };
        });
      });
    render(
      <NavigationContext.Provider
        value={
          {
            navigate: mockNavigate,
            isFocused: () => true,
            addListener: () => () => {},
          } as any
        }>
        <ChatScreen />
      </NavigationContext.Provider>,
      {withBottomSheetProvider: true},
    );
    await abre('memoria');
    expect(mockNavigate.mock.calls).toEqual([
      [ROUTES.ARKA, {pagina: 'memoria'}],
    ]);
    await abre('../otra');
    expect(mockNavigate).toHaveBeenCalledTimes(1);
    expect(entradas.pendiente).toBeUndefined();
    expect(mockSend).not.toHaveBeenCalled();
  });

  it.each([
    ['prueba', [ROUTES.BENCHMARK]],
    ['modelos', [ROUTES.MODELS]],
    ['memoria', [ROUTES.ARKA, {pagina: 'memoria'}]],
    ['seguridad', [ROUTES.ARKA, {pagina: 'seguridad'}]],
    ['tareas', [ROUTES.ARKA, {pagina: 'tareas'}]],
    ['codigo', [ROUTES.CODIGO]],
    ['codigo_nuevo', [ROUTES.CODIGO, {pide: 'haz una página web'}]],
    ['revisar', [ROUTES.REVISAR]],
    ['revisar_app', [ROUTES.REVISAR, {dicho: 'haz una página web'}]],
  ] as const)('una orden abre la página «%s»', (pagina, destino) => {
    render(
      <NavigationContext.Provider
        value={
          {
            navigate: mockNavigate,
            isFocused: () => true,
            addListener: () => () => {},
          } as any
        }>
        <ChatScreen />
      </NavigationContext.Provider>,
      {withNavigation: true, withBottomSheetProvider: true},
    );
    mockAbrir(pagina, 'haz una página web');
    expect(mockNavigate.mock.calls).toEqual([destino]);
  });

  it('stops a spoken turn with the chat Stop', () => {
    renderScreen();

    mockPort.stop();

    expect(mockStop).toHaveBeenCalledTimes(1);
  });

  it('ends voice mode when a video Pal takes over the chat', () => {
    const activePal = Object.getOwnPropertyDescriptor(
      chatSessionStore,
      'activePalId',
    )!.get as jest.Mock;
    const pals = palStore.pals;
    palStore.pals = [{id: 'video-pal', capabilities: {video: true}}] as any;
    activePal.mockReturnValue('video-pal');

    renderScreen();

    expect(mockEnd).toHaveBeenCalled();
    activePal.mockReturnValue(null);
    palStore.pals = pals;
  });
});
