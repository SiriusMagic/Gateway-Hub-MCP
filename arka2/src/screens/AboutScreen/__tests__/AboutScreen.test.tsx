import fs from 'fs';
import path from 'path';

import React from 'react';
import {Alert, Linking} from 'react-native';
import Clipboard from '@react-native-clipboard/clipboard';

import {render as baseRender, fireEvent} from '../../../../jest/test-utils';
import {AboutScreen} from '../AboutScreen';
import licenses from '../../../assets/licenses/packages.json';
import {l10n} from '../../../locales';
import {uiStore} from '../../../store';

const ROOT = path.join(__dirname, '../../../..');

const render = (ui: React.ReactElement) =>
  baseRender(ui, {withBottomSheetProvider: true});

jest.mock('react-native-device-info', () => ({
  getVersion: jest.fn().mockReturnValue('2.0.0-a1'),
  getBuildNumber: jest.fn().mockReturnValue('90'),
}));

jest.mock('@react-native-clipboard/clipboard', () => ({
  setString: jest.fn(),
}));

jest.spyOn(Linking, 'openURL').mockResolvedValue(undefined);
jest.spyOn(Alert, 'alert');

describe('AboutScreen', () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  it('shows the name, the version and the privacy text, and no PocketPal brand', () => {
    const {getByText, queryByText} = render(<AboutScreen />);

    expect(getByText('Arka')).toBeTruthy();
    expect(getByText('v2.0.0-a1 (90)')).toBeTruthy();
    expect(getByText(l10n.en.about.privacyText)).toBeTruthy();
    expect(queryByText(/PocketPal/)).toBeNull();
  });

  it('copies the version', () => {
    const {getByText} = render(<AboutScreen />);

    fireEvent.press(getByText('v2.0.0-a1 (90)'));

    expect(Clipboard.setString).toHaveBeenCalledWith('Arka 2.0.0-a1 (90)');
    expect(Alert.alert).toHaveBeenCalledWith(
      l10n.en.about.versionCopiedTitle,
      l10n.en.about.versionCopiedDescription,
    );
  });

  it('replays the introduction', () => {
    const {getByTestId} = render(<AboutScreen />);
    fireEvent.press(getByTestId('replay-onboarding-button'));
    expect(uiStore.replayOnboarding).toHaveBeenCalledTimes(1);
  });

  it('shows the whole PocketPal notice and a package text, without the network', () => {
    const {getByTestId, getByText} = render(<AboutScreen />);

    fireEvent.press(getByTestId('about-licenses'));

    expect(getByTestId('pocketpal-license').props.children).toBe(
      fs.readFileSync(path.join(ROOT, 'LICENSE-POCKETPAL'), 'utf8').trim(),
    );
    const entry = licenses.packages.find(p => p.name === 'llama.rn')!;
    fireEvent.press(getByText(`llama.rn ${entry.version}`));
    expect(getByText(licenses.texts[entry.text])).toBeTruthy();
    expect(getByText(l10n.en.about.phononNoticesCredit)).toBeTruthy();
    expect(Linking.openURL).not.toHaveBeenCalled();
  });
});
