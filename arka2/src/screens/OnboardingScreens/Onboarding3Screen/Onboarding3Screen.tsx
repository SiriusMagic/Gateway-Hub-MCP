import React from 'react';
import {View} from 'react-native';
import {Text} from 'react-native-paper';
import {observer} from 'mobx-react';

import {OnboardingScaffold} from '../components/OnboardingScaffold';
import {OnboardingBottomBar} from '../components/OnboardingBottomBar';
import {OnboardingContent} from '../components/OnboardingContent';
import {ItalicAccentTitle} from '../components/ItalicAccentTitle';
import {HighlightText} from '../components/HighlightText';
import {useOnboardingHandlers} from '../useOnboardingHandlers';
import {ArkaMark} from '../../../components/ArkaMark';
import {CloudIcon} from '../../../assets/icons';
import {useTheme} from '../../../hooks';
import {createStyles} from './styles';


export const Onboarding3Screen: React.FC = observer(() => {
  const {l10n, next, goBack} = useOnboardingHandlers(3);
  const t = l10n.onboarding;
  const theme = useTheme();
  const styles = createStyles(theme);
  return (
    <OnboardingScaffold
      step={3}
      illustration={
        <View
          style={styles.cards}
          accessibilityElementsHidden
          importantForAccessibility="no-hide-descendants">
          <View style={[styles.card, styles.own]}>
            <ArkaMark size={64} />
            <Text style={styles.name}>{t.screen3.phoneTitle}</Text>
            <Text style={styles.detail}>{t.screen3.phoneDetail}</Text>
          </View>
          <View style={[styles.card, styles.cloud]}>
            <CloudIcon width={64} height={64} stroke={theme.colors.outline} />
            <Text style={styles.name}>{t.screen3.cloudTitle}</Text>
            <Text style={styles.detail}>{t.screen3.cloudDetail}</Text>
          </View>
        </View>
      }
      content={
        <OnboardingContent
          eyebrow={t.screen3.eyebrow}
          title={
            <ItalicAccentTitle
              title={t.screen3.title}
              accent={t.screen3.titleAccent}
            />
          }
          body={
            <HighlightText
              body={t.screen3.body}
              phrases={[t.screen3.highlight]}
            />
          }
        />
      }
      bottomBar={
        <OnboardingBottomBar
          primaryLabel={t.screen3.cta}
          onPrimary={next}
          onBack={goBack}
          backAccessibilityLabel={t.back}
        />
      }
    />
  );
});
