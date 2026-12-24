import React, {useContext} from 'react';
import {TouchableOpacity} from 'react-native';
import {DrawerNavigationProp} from '@react-navigation/drawer';
import {useNavigation} from '@react-navigation/native';

import {styles} from './styles';
import {MenuIcon} from '../../assets/icons';
import {useTheme} from '../../hooks';
import {L10nContext} from '../../utils';

export const HeaderLeft: React.FC = () => {
  const theme = useTheme();
  const l10n = useContext(L10nContext);
  const navigation = useNavigation<DrawerNavigationProp<any>>();

  return (
    <TouchableOpacity
      style={[styles.menuIcon]}
      testID="menu-button"
      accessibilityLabel={l10n.common.openMenu}
      onPress={() => navigation.openDrawer()}>
      <MenuIcon stroke={theme.colors.primary} />
    </TouchableOpacity>
  );
};
