import React from 'react';
import {FlatList, useWindowDimensions} from 'react-native';
import {fireEvent} from '@testing-library/react-native';

import {render} from '../../../../jest/test-utils';
import {createPal} from '../../../../jest/fixtures/pals';
import {l10n} from '../../../locales';
import {palStore} from '../../../store';

import {PalsScreen} from '../PalsScreen';
import {PalGridRow} from '../components';

jest.mock('../../../components/PalsSheets', () => {
  const {Text} = require('react-native');
  return {
    PalSheet: ({pal}: any) => <Text testID="pal-sheet">{pal.name}</Text>,
  };
});

const mockWindow = {width: 400, height: 800, scale: 1, fontScale: 1};
jest.mock('react-native/Libraries/Utilities/useWindowDimensions', () => ({
  __esModule: true,
  default: jest.fn(),
}));

const text = l10n.en.palsScreen;

const renderScreen = () => render(<PalsScreen />, {withNavigation: true});

describe('PalsScreen', () => {
  beforeEach(() => {
    (useWindowDimensions as jest.Mock).mockReturnValue(mockWindow);
    palStore.pals = [
      createPal({id: 'a', name: 'Ada', description: 'Maths helper'}),
      createPal({id: 'b', name: 'Lens', capabilities: {video: true}}),
    ];
  });

  it('lists every pal stored on the device', () => {
    const {getByText} = renderScreen();
    expect(getByText('Ada')).toBeTruthy();
    expect(getByText('Lens')).toBeTruthy();
  });

  it('keeps only video pals under the video filter', () => {
    const {getByTestId, getByText, queryByText} = renderScreen();
    fireEvent.press(getByTestId('filter-chip-video'));
    expect(getByText('Lens')).toBeTruthy();
    expect(queryByText('Ada')).toBeNull();

    fireEvent.press(getByTestId('filter-chip-all'));
    expect(getByText('Ada')).toBeTruthy();
  });

  it('searches names and descriptions, and clears on close', () => {
    const {getByTestId, getByPlaceholderText, getByText, queryByText} =
      renderScreen();
    fireEvent.press(getByTestId('bottom-action-search'));
    const input = getByPlaceholderText(text.searchAllPals);

    fireEvent.changeText(input, 'MATHS');
    expect(getByText('Ada')).toBeTruthy();
    expect(queryByText('Lens')).toBeNull();

    fireEvent.changeText(input, 'nobody');
    expect(getByText(text.emptyNoMatches)).toBeTruthy();

    fireEvent.press(getByTestId('bottom-action-search'));
    expect(getByText('Lens')).toBeTruthy();
  });

  it('says how to start when there are no pals', () => {
    palStore.pals = [];
    expect(renderScreen().getByText(text.emptyNoPals)).toBeTruthy();
  });

  it('opens the editor with the pressed pal', () => {
    const {getByText, getByTestId} = renderScreen();
    fireEvent.press(getByText('Ada'));
    expect(getByTestId('pal-sheet').props.children).toBe('Ada');
  });

  it('reflows the flat list on a width change without remounting it', () => {
    const {getByTestId, UNSAFE_getByType, UNSAFE_getAllByType} = renderScreen();
    const list = UNSAFE_getByType(FlatList).instance;
    expect(UNSAFE_getAllByType(PalGridRow)[0].props.row.items).toHaveLength(2);

    (useWindowDimensions as jest.Mock).mockReturnValue({
      ...mockWindow,
      width: 500,
    });
    const before = UNSAFE_getAllByType(PalGridRow)[0].props.cardWidth;
    // The mocked hook does not re-render by itself.
    fireEvent.press(getByTestId('bottom-action-search'));
    expect(UNSAFE_getByType(FlatList).instance).toBe(list);
    expect(UNSAFE_getAllByType(PalGridRow)[0].props.cardWidth).not.toBe(before);
  });
});
