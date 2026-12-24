import React, {useState, useContext} from 'react';
import {View, FlatList, useWindowDimensions} from 'react-native';
import {Text} from 'react-native-paper';
import {observer} from 'mobx-react-lite';

import {PlusIcon} from '../../assets/icons';

import {useTheme} from '../../hooks';
import {createStyles} from './styles';
import {L10nContext} from '../../utils';
import {chunkIntoRows, computePalGridLayout} from './palGridLayout';

import {
  BottomActionBar,
  ExpandableSearch,
  FilterChips,
  FilterType,
  PalGridRow,
} from './components';

// Unified pal sheet component
import {PalSheet} from '../../components/PalsSheets';

// Pal template factories
import {
  createNewAssistantPal,
  createNewRoleplayPal,
  createNewVideoPal,
  preparePalForEditing,
} from '../../utils/pal-templates';

import {palStore, Pal} from '../../store';
import {hasVideoCapability} from '../../utils/pal-capabilities';

const NEW_PAL = {
  assistant: createNewAssistantPal,
  roleplay: createNewRoleplayPal,
  video: createNewVideoPal,
};

const matches = (pal: Pal, query: string): boolean => {
  const needle = query.trim().toLowerCase();
  return (
    pal.name.toLowerCase().includes(needle) ||
    (pal.description ?? '').toLowerCase().includes(needle)
  );
};

export const PalsScreen: React.FC = observer(() => {
  const theme = useTheme();
  const styles = createStyles(theme);
  const l10n = useContext(L10nContext);
  const {width: windowWidth} = useWindowDimensions();

  const [activeFilter, setActiveFilter] = useState<FilterType>('all');
  const [isSearchExpanded, setIsSearchExpanded] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [currentPal, setCurrentPal] = useState<Partial<Pal> | null>(null);

  const toggleSearch = () => {
    setIsSearchExpanded(!isSearchExpanded);
    setSearchQuery('');
  };

  const {columns, cardWidth} = computePalGridLayout(windowWidth);
  const rows = chunkIntoRows(
    palStore.pals.filter(
      pal =>
        (activeFilter === 'all' || hasVideoCapability(pal)) &&
        matches(pal, searchQuery),
    ),
    columns,
  );

  const renderEmptyState = () => (
    <View style={styles.emptyState}>
      <PlusIcon stroke={theme.colors.onSurfaceVariant} width={48} height={48} />
      <Text style={styles.emptyStateText}>
        {palStore.pals.length === 0
          ? l10n.palsScreen.emptyNoPals
          : l10n.palsScreen.emptyNoMatches}
      </Text>
    </View>
  );

  return (
    <View style={styles.container}>
      <ExpandableSearch
        isExpanded={isSearchExpanded}
        query={searchQuery}
        onQueryChange={setSearchQuery}
        onClose={toggleSearch}
      />

      <FilterChips
        activeFilter={activeFilter}
        onFilterChange={setActiveFilter}
      />

      <FlatList
        data={rows}
        keyExtractor={row => row.key}
        renderItem={({item}) => (
          <PalGridRow
            row={item}
            cardWidth={cardWidth}
            onPalPress={pal => setCurrentPal(preparePalForEditing(pal))}
          />
        )}
        contentContainerStyle={styles.listContainer}
        ListEmptyComponent={renderEmptyState}
        showsVerticalScrollIndicator={false}
        testID="pals-flat-list"
      />

      <BottomActionBar
        onSearchPress={toggleSearch}
        onCreatePal={type => setCurrentPal(NEW_PAL[type]())}
      />

      {/* Unified Pal Creation/Editing Sheet */}
      {currentPal && (
        <PalSheet
          isVisible
          onClose={() => setCurrentPal(null)}
          pal={currentPal}
        />
      )}
    </View>
  );
});

export default PalsScreen;
