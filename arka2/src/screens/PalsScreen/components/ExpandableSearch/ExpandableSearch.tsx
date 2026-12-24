import React, {useState, useEffect, useContext} from 'react';
import {View, Animated, TextInput, TouchableOpacity} from 'react-native';

import {observer} from 'mobx-react-lite';

import {SearchIcon, XIcon} from '../../../../assets/icons';

import {useTheme} from '../../../../hooks';
import {L10nContext} from '../../../../utils';

import {createStyles} from './styles';

interface ExpandableSearchProps {
  isExpanded: boolean;
  query: string;
  onQueryChange: (query: string) => void;
  onClose: () => void;
}

export const ExpandableSearch: React.FC<ExpandableSearchProps> = observer(
  ({isExpanded, query, onQueryChange, onClose}) => {
    const theme = useTheme();
    const styles = createStyles(theme);
    const l10n = useContext(L10nContext);

    const [animatedHeight] = useState(new Animated.Value(0));

    useEffect(() => {
      Animated.timing(animatedHeight, {
        toValue: isExpanded ? 70 : 0,
        duration: 250,
        useNativeDriver: false,
      }).start();
    }, [isExpanded, animatedHeight]);

    if (!isExpanded) {
      return null;
    }

    return (
      <Animated.View
        style={[styles.container, {height: animatedHeight}]}
        testID="expandable-search">
        <View style={styles.searchContent}>
          <View style={styles.searchInputContainer}>
            <SearchIcon
              stroke={theme.colors.onSurfaceVariant}
              width={20}
              height={20}
              style={styles.searchIcon}
            />
            <TextInput
              placeholder={l10n.palsScreen.searchAllPals}
              placeholderTextColor={theme.colors.onSurfaceVariant}
              value={query}
              onChangeText={onQueryChange}
              style={styles.searchInput}
              autoFocus={isExpanded}
              returnKeyType="search"
              testID="search-input"
            />
            {query.length > 0 && (
              <TouchableOpacity
                onPress={() => onQueryChange('')}
                style={styles.clearButton}
                testID="clear-search-button">
                <XIcon
                  stroke={theme.colors.onSurfaceVariant}
                  width={16}
                  height={16}
                />
              </TouchableOpacity>
            )}
          </View>

          <View style={styles.searchActions}>
            <TouchableOpacity
              onPress={onClose}
              style={styles.closeButton}
              testID="close-search-button">
              <XIcon
                stroke={theme.colors.onSurfaceVariant}
                width={18}
                height={18}
              />
            </TouchableOpacity>
          </View>
        </View>
      </Animated.View>
    );
  },
);
