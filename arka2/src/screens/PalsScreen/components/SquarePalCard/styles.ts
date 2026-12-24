import {StyleSheet} from 'react-native';
import {Theme} from '../../../../utils/types';

export const createStyles = (theme: Theme) =>
  StyleSheet.create({
    cardOuter: {
      flex: 1,
    },
    container: {
      flex: 1,
      marginBottom: 16,
    },
    card: {
      flex: 1,
      height: '100%',
      backgroundColor: theme.colors.background,
      borderRadius: 16,
      borderWidth: 1,
      borderColor: theme.colors.outline,
      // Add subtle shadow for depth (only in light mode)
      ...(theme.dark
        ? {}
        : {
            shadowColor: theme.colors.shadow,
            shadowOffset: {width: 0, height: 2},
            shadowOpacity: 0.05,
            shadowRadius: 8,
            elevation: 2,
          }),
    },
    cardInner: {
      flex: 1,
    },
    cardContent: {
      flex: 1,
      padding: 12,
    },
    thumbnail: {
      width: '100%',
      height: 80, // Increased from 60px for better image display
      backgroundColor: theme.colors.primaryContainer,
      borderRadius: 12,
      alignItems: 'center',
      justifyContent: 'center',
      marginBottom: 8, // Reduced from 12px to save space
      position: 'relative',
      overflow: 'hidden',
    },
    thumbnailImage: {
      width: '100%',
      height: '100%',
      borderRadius: 12,
    },
    thumbnailText: {
      fontSize: 24,
      fontWeight: 'bold',
      color: theme.colors.onPrimaryContainer,
    },

    chatButton: {
      position: 'absolute',
      bottom: 6,
      right: 6,
      backgroundColor: theme.colors.surface,
      borderRadius: 14,
      width: 28,
      height: 28,
      alignItems: 'center',
      justifyContent: 'center',
      // Add subtle shadow for prominence
      ...(theme.dark
        ? {
            borderWidth: 1,
            borderColor: theme.colors.outline,
          }
        : {
            shadowColor: theme.colors.shadow,
            shadowOffset: {width: 0, height: 2},
            shadowOpacity: 0.1,
            shadowRadius: 4,
            elevation: 3,
          }),
    },
    content: {
      flex: 1,
      justifyContent: 'space-between',
      minHeight: 0, // Allow content to shrink
    },
    header: {
      flexDirection: 'row',
      alignItems: 'flex-start',
      justifyContent: 'space-between',
      marginBottom: 2, // Reduced from 4px
      gap: 4,
      minHeight: 18, // Ensure minimum height for content
    },
    middleContent: {
      justifyContent: 'flex-start',
    },
    palName: {
      fontSize: 14,
      fontWeight: '600',
      color: theme.colors.onSurface,
      flex: 1,
      lineHeight: 18,
      letterSpacing: 0.1, // Subtle letter spacing for better readability
    },
    description: {
      fontSize: 11,
      color: theme.colors.onSurfaceVariant,
      lineHeight: 14,
      marginBottom: 4, // Reduced from 6px
    },
    nameSection: {
      flex: 1,
      flexDirection: 'row',
      alignItems: 'flex-start',
      gap: 4,
    },
    headerActions: {
      flexDirection: 'row',
      alignItems: 'center',
      gap: 8,
    },
    actionButton: {
      margin: 0,
      padding: 0,
      width: 24,
      height: 24,
    },
    warningContainer: {
      flexDirection: 'row',
      alignItems: 'center',
      gap: 2,
      paddingHorizontal: 6,
      paddingVertical: 3,
      borderRadius: 6,
      backgroundColor: theme.colors.errorContainer + '20', // 20% opacity
      borderWidth: 0.5,
      borderColor: theme.colors.error + '40', // 40% opacity
      marginBottom: 4,
      // Add subtle glow effect in dark mode
      ...(theme.dark
        ? {
            shadowColor: theme.colors.error,
            shadowOffset: {width: 0, height: 0},
            shadowOpacity: 0.15,
            shadowRadius: 4,
          }
        : {}),
    },
    warningIcon: {
      margin: 0,
      padding: 0,
      width: 14,
      height: 14,
    },
    warningText: {
      flex: 1,
      fontSize: 9,
      lineHeight: 11,
      color: theme.colors.error,
      fontWeight: '500',
    },
  });
