import React, {useContext, useMemo, useState} from 'react';
import {Pressable, View} from 'react-native';
import {Text} from 'react-native-paper';
import {useSafeAreaInsets} from 'react-native-safe-area-context';

import {Sheet} from '../../components';
import {useTheme} from '../../hooks';
import {L10nContext} from '../../utils';
import licenses from '../../assets/licenses/packages.json';
import phononNotices from '../../assets/licenses/phononThirdPartyNotices.json';
import {createStyles} from './styles';
import {reflowNotice} from './reflowNotice';

interface LicensesSheetProps {
  isVisible: boolean;
  onClose: () => void;
}

/** Every notice ships inside the APK, so this sheet never needs a connection. */
export const LicensesSheet: React.FC<LicensesSheetProps> = ({
  isVisible,
  onClose,
}) => {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const styles = createStyles(theme, insets);
  const l10n = useContext(L10nContext);
  const [open, setOpen] = useState<string | null>(null);
  const phonon = useMemo(() => phononNotices.map(reflowNotice), []);

  return (
    <Sheet
      title={l10n.about.licenses}
      isVisible={isVisible}
      displayFullHeight
      onClose={onClose}>
      <Sheet.ScrollView
        contentContainerStyle={styles.noticesContent}
        testID="about-licenses-sheet">
        <Text style={styles.noticesCredit}>{l10n.about.licensesIntro}</Text>
        <Text style={styles.sectionTitle}>PocketPal AI</Text>
        <Text selectable style={styles.noticesText} testID="pocketpal-license">
          {licenses.pocketpal}
        </Text>
        <Text style={[styles.sectionTitle, styles.noticesHeading]}>
          {l10n.about.licensesPackages}
        </Text>
        {licenses.packages.map(entry => {
          const key = `${entry.name}@${entry.version}`;
          const text = entry.text >= 0 ? licenses.texts[entry.text] : null;
          const isOpen = open === key;
          return (
            <View key={key}>
              <Pressable
                style={styles.packageRow}
                disabled={!text}
                accessibilityRole={text ? 'button' : undefined}
                accessibilityState={text ? {expanded: isOpen} : undefined}
                onPress={() => setOpen(isOpen ? null : key)}>
                <Text style={styles.packageName}>
                  {entry.name}
                  {entry.version ? ` ${entry.version}` : ''}
                </Text>
                <Text style={styles.noticesText}>{entry.license}</Text>
              </Pressable>
              {isOpen && (
                <Text selectable style={styles.noticesText}>
                  {text}
                </Text>
              )}
            </View>
          );
        })}
        <Text style={[styles.sectionTitle, styles.noticesHeading]}>Phonon</Text>
        <Text style={styles.noticesCredit}>
          {l10n.about.phononNoticesCredit}
        </Text>
        {phonon.map((section, i) => (
          <Text key={i} selectable style={styles.noticesText}>
            {section}
          </Text>
        ))}
      </Sheet.ScrollView>
    </Sheet>
  );
};
