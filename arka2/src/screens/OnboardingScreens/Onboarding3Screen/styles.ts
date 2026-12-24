import {StyleSheet} from 'react-native';

import type {Theme} from '../../../utils/types';

export const createStyles = (theme: Theme) =>
  StyleSheet.create({
    cards: {
      flexDirection: 'row',
      alignItems: 'stretch',
      justifyContent: 'center',
      gap: 12,
    },
    card: {
      flex: 1,
      maxWidth: 170,
      alignItems: 'center',
      gap: 8,
      paddingHorizontal: 12,
      paddingVertical: 20,
      borderRadius: 24,
    },
    own: {
      backgroundColor: theme.colors.surface,
      transform: [{rotate: '-4deg'}],
    },
    cloud: {
      backgroundColor: theme.colors.surfaceContainerHigh,
      transform: [{rotate: '4deg'}],
    },
    name: {
      ...theme.fonts.titleMedium,
      color: theme.colors.onSurface,
      textAlign: 'center',
    },
    detail: {
      ...theme.fonts.bodySmall,
      color: theme.colors.onSurfaceVariant,
      textAlign: 'center',
    },
  });
