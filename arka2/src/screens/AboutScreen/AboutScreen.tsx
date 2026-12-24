import React, {useContext, useState} from 'react';
import {View, ScrollView, TouchableOpacity, Alert} from 'react-native';

import DeviceInfo from 'react-native-device-info';
import Clipboard from '@react-native-clipboard/clipboard';
import {Text, Button} from 'react-native-paper';
import {SafeAreaView, useSafeAreaInsets} from 'react-native-safe-area-context';
import {BuildInfo} from 'llama.rn';

import {ArkaMark} from '../../components';
import {CopyIcon} from '../../assets/icons';
import {useTheme} from '../../hooks';
import {L10nContext} from '../../utils';
import {uiStore} from '../../store';
import {createStyles} from './styles';
import {LicensesSheet} from './LicensesSheet';

export const AboutScreen: React.FC = () => {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const styles = createStyles(theme, insets);
  const l10n = useContext(L10nContext);
  const [showLicenses, setShowLicenses] = useState(false);
  const version = DeviceInfo.getVersion();
  const build = DeviceInfo.getBuildNumber();

  const copyVersionToClipboard = () => {
    Clipboard.setString(`Arka ${version} (${build})`);
    Alert.alert(
      l10n.about.versionCopiedTitle,
      l10n.about.versionCopiedDescription,
    );
  };

  return (
    <SafeAreaView style={styles.safeArea} edges={['bottom']}>
      <ScrollView contentContainerStyle={styles.container}>
        <View style={styles.card}>
          <View style={styles.header}>
            <View style={styles.headerContent}>
              <ArkaMark size={64} />
              <Text variant="titleLarge" style={styles.title}>
                Arka
              </Text>
              <Text variant="bodyMedium" style={styles.description}>
                {l10n.about.description}
              </Text>
              <View style={styles.versionContainer}>
                <TouchableOpacity
                  style={styles.versionButton}
                  accessibilityRole="button"
                  onPress={copyVersionToClipboard}>
                  <Text style={styles.versionText}>
                    v{version} ({build})
                  </Text>
                  <CopyIcon
                    width={16}
                    height={16}
                    stroke={theme.colors.textSecondary}
                  />
                </TouchableOpacity>
              </View>
              <Text style={styles.llamaBuildText}>
                llama.cpp {BuildInfo.number} ({BuildInfo.commit.substring(0, 7)}
                )
              </Text>
            </View>
          </View>

          <View style={styles.section}>
            <Text style={styles.sectionTitle}>{l10n.about.privacyTitle}</Text>
            <Text variant="bodyMedium" style={styles.description}>
              {l10n.about.privacyText}
            </Text>
          </View>

          <View style={styles.section}>
            <Text style={styles.sectionTitle}>{l10n.about.tour}</Text>
            <Text variant="bodyMedium" style={styles.description}>
              {l10n.about.tourDescription}
            </Text>
            <Button
              testID="replay-onboarding-button"
              mode="outlined"
              onPress={() => uiStore.replayOnboarding()}
              style={styles.actionButton}>
              {l10n.about.showIntroButton}
            </Button>
          </View>

          <View style={styles.section}>
            <Button
              testID="about-licenses"
              mode="outlined"
              onPress={() => setShowLicenses(true)}
              style={styles.actionButton}>
              {l10n.about.licenses}
            </Button>
          </View>
        </View>
      </ScrollView>

      <LicensesSheet
        isVisible={showLicenses}
        onClose={() => setShowLicenses(false)}
      />
    </SafeAreaView>
  );
};
