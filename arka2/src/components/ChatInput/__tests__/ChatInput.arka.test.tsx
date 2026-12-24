import * as React from 'react';

import {runInAction} from 'mobx';

import {user} from '../../../../jest/fixtures';
import {act, fireEvent, render} from '../../../../jest/test-utils';
import nativaReal from '../../../specs/NativeArkaBrain';
import {modelStore, uiStore} from '../../../store';
import {l10n} from '../../../locales';
import {UserContext} from '../../../utils';
import {ChatInput} from '../ChatInput';

jest.mock('../../../specs/NativeArkaBrain', () => ({
  __esModule: true,
  default: {entiende: jest.fn(), olvidar: jest.fn()},
}));
const nativa = nativaReal as unknown as {entiende: jest.Mock};

const enviar = async (texto: string) => {
  const onSendPress = jest.fn();
  const v = render(
    <UserContext.Provider value={user}>
      <ChatInput
        onSendPress={onSendPress}
        sendButtonVisibilityMode="always"
        textInputProps={{defaultValue: texto}}
      />
    </UserContext.Provider>,
  );
  await act(async () => {
    fireEvent.press(v.getByTestId('send-button'));
  });
  return {...v, onSendPress};
};

describe('ChatInput sin modelo cargado', () => {
  beforeEach(() => {
    uiStore.ordenesEnChat = true;
    runInAction(() => {
      modelStore.activeModelId = undefined;
    });
  });

  it('manda una orden', async () => {
    nativa.entiende.mockResolvedValue(true);
    const {onSendPress} = await enviar('pon una alarma a las 7');
    expect(onSendPress).toHaveBeenCalledWith(
      expect.objectContaining({text: 'pon una alarma a las 7'}),
    );
  });

  it('dos toques seguidos mandan la orden una sola vez', async () => {
    let contesta: (v: boolean) => void = () => {};
    nativa.entiende.mockReturnValue(
      new Promise<boolean>(resolve => {
        contesta = resolve;
      }),
    );
    const {onSendPress, getByTestId} = await enviar('llama a Ana');
    await act(async () => {
      fireEvent.press(getByTestId('send-button'));
    });
    await act(async () => contesta(true));
    expect(onSendPress).toHaveBeenCalledTimes(1);
  });

  it('lo demás sigue avisando de que falta el modelo', async () => {
    nativa.entiende.mockResolvedValue(false);
    const {onSendPress, getByText} = await enviar('hola');
    expect(onSendPress).not.toHaveBeenCalled();
    expect(getByText(l10n.en.chat.cannotSendWithoutModel)).toBeTruthy();
  });
});
