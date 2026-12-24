import {Alert} from 'react-native';

import {t} from '../locales';
import {chatSessionStore, modelStore, uiStore} from '../store';
import {ROUTES} from './navigationConstants';
import type {Pal} from '../types/pal';
import type {Model} from './types';

interface NavigationLike {
  navigate: (route: string) => void;
}

const loadPalDefaultModel = async (localPal: Pal) => {
  const palDefaultModel = modelStore.availableModels.find(
    m => m.id === localPal.defaultModel?.id,
  );
  if (!palDefaultModel) {
    return;
  }
  if (!modelStore.activeModel) {
    await modelStore.selectModel(palDefaultModel);
  } else if (palDefaultModel.id !== modelStore.activeModelId) {
    const l10n = uiStore.l10n.palsScreen.switchModel;
    Alert.alert(
      l10n.title,
      t(l10n.message, {modelName: palDefaultModel.name}),
      [
        {text: l10n.keep, style: 'cancel'},
        {
          text: l10n.confirm,
          onPress: () => {
            modelStore.selectModel(palDefaultModel);
          },
        },
      ],
    );
  }
};

export const activatePalWithModel = async (
  localPal: Pal,
  navigation: NavigationLike,
  model?: Model,
): Promise<void> => {
  if (model) {
    await modelStore.selectModel(model);
    await chatSessionStore.setActivePal(localPal.id);
  } else {
    await chatSessionStore.setActivePal(localPal.id);
    await loadPalDefaultModel(localPal);
  }
  navigation.navigate(ROUTES.CHAT);
};
