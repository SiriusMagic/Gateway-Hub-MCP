import React, {useMemo, useRef, ReactNode, useState} from 'react';
import {StyleSheet, View} from 'react-native';

import {observer} from 'mobx-react';
import {NavigationContext, type NavigationProp} from '@react-navigation/native';
import {runInAction} from 'mobx';

import {
  Bubble,
  ChatView,
  ErrorSnackbar,
  VoiceMemorySheet,
  VoiceModeControlsContext,
  VoiceModeView,
  VoiceSetupSheet,
} from '../../components';
import {PalSheet} from '../../components/PalsSheets';

import {entradas} from '../../arka/entradas';
import {
  hayOrdenes,
  PAGINAS_DE_ARKA,
  type PaginaDeArka,
} from '../../arka/ordenes';
import {useChatSession, useVoiceMode} from '../../hooks';
import {Pal} from '../../types/pal';

import {
  modelStore,
  chatSessionStore,
  palStore,
  serverStore,
  ttsStore,
  uiStore,
  voiceModeStore,
} from '../../store';
import {hasVideoCapability} from '../../utils/pal-capabilities';

import {L10nContext} from '../../utils';
import {
  clampEffort,
  resolveReasoningCapability,
} from '../../utils/reasoningCapability';
import {MessageType} from '../../utils/types';
import {user, assistant} from '../../utils/chat';
import {ROUTES} from '../../utils/navigationConstants';

import {VideoPalScreen} from './VideoPalScreen';

const renderBubble = ({
  child,
  message,
  nextMessageInGroup,
}: {
  child: ReactNode;
  message: MessageType.Any;
  nextMessageInGroup: boolean;
}) => (
  <Bubble
    child={child}
    message={message}
    nextMessageInGroup={nextMessageInGroup}
  />
);

export const ChatScreen: React.FC = observer(() => {
  const currentMessageInfo = useRef<{
    createdAt: number;
    id: string;
    sessionId: string;
  } | null>(null);
  const l10n = React.useContext(L10nContext);

  const activePalId = chatSessionStore.activePalId;
  const activePal = activePalId
    ? palStore.pals.find(p => p.id === activePalId)
    : undefined;
  const isVideoPal = activePal && hasVideoCapability(activePal);

  // State for pal sheet
  const [isPalSheetVisible, setIsPalSheetVisible] = useState(false);

  const navigation = React.useContext(NavigationContext) as
    | NavigationProp<any>
    | undefined;
  // «Ajustes del modelo», «mide la velocidad del modelo».
  const abrirPagina = React.useCallback(
    (pagina: PaginaDeArka, dicho?: string) => {
      switch (pagina) {
        case 'prueba':
          return navigation?.navigate(ROUTES.BENCHMARK);
        case 'modelos':
          return navigation?.navigate(ROUTES.MODELS);
        case 'codigo':
          return navigation?.navigate(ROUTES.CODIGO);
        case 'codigo_nuevo':
          return navigation?.navigate(ROUTES.CODIGO, {pide: dicho});
        case 'revisar':
          return navigation?.navigate(ROUTES.REVISAR);
        case 'revisar_app':
          return navigation?.navigate(ROUTES.REVISAR, {dicho});
        case 'servidor_usar':
        case 'servidor_dejar':
          return navigation?.navigate(ROUTES.ARKA, {
            pagina: 'servidor',
            hacer: pagina === 'servidor_usar' ? 'usar' : 'dejar',
          });
        default:
          return navigation?.navigate(ROUTES.ARKA, {pagina});
      }
    },
    [navigation],
  );
  const ensenarOrden = React.useCallback(
    (texto: string) =>
      navigation?.navigate(ROUTES.ARKA, {pagina: 'frases', texto}),
    [navigation],
  );

  // El botón rápido, los atajos y «Compartir con» acaban siempre en el chat,
  // que los atiende en cuanto se ve (`ChatView`).
  React.useEffect(() => entradas.escuchar(), []);
  const {pendiente} = entradas;
  const hayEntrada = !!pendiente;
  const paginaPedida =
    pendiente?.tipo === 'pagina' ? pendiente.texto : undefined;
  React.useEffect(() => {
    if (!hayEntrada) {
      return;
    }
    // Del panel del asistente: una página de Arka, y nada más. Llega en un
    // Intent, así que ninguna de las que cambian algo.
    if (paginaPedida !== undefined) {
      entradas.atender();
      if (
        PAGINAS_DE_ARKA.includes(paginaPedida as PaginaDeArka) &&
        !/^servidor_/.test(paginaPedida)
      ) {
        abrirPagina(paginaPedida as PaginaDeArka);
      }
      return;
    }
    if (isVideoPal) {
      chatSessionStore.resetActiveSession();
      chatSessionStore.setActivePal(undefined).catch(() => {});
    }
    navigation?.navigate(ROUTES.CHAT);
  }, [hayEntrada, paginaPedida, abrirPagina, isVideoPal, navigation]);

  const {handleSendPress, handleStopPress} = useChatSession(
    currentMessageInfo,
    user,
    assistant,
    abrirPagina,
  );

  const voiceMode = useVoiceMode({
    port: {
      send: async (text, onTurnCreated) => {
        await handleSendPress(
          {text, type: 'text'},
          {spoken: true, onTurnCreated},
        );
      },
      stop: () => handleStopPress(),
    },
  });
  const {tapCloud, toggleMute, end, dismissSheet} = voiceMode;
  React.useEffect(() => {
    if (isVideoPal) {
      end();
    }
  }, [isVideoPal, end]);
  const voiceControls = useMemo(
    () => ({tapCloud, toggleMute, end}),
    [tapCloud, toggleMute, end],
  );
  const handleCloseVoiceSetup = React.useCallback(
    () => dismissSheet('setup'),
    [dismissSheet],
  );
  const handleCloseVoiceMemory = React.useCallback(
    () => dismissSheet('memory'),
    [dismissSheet],
  );

  // Callback handler for opening pal sheet
  const handleOpenPalSheet = React.useCallback((_pal: Pal) => {
    setIsPalSheetVisible(true);
  }, []);

  const handleClosePalSheet = React.useCallback(() => {
    setIsPalSheetVisible(false);
  }, []);

  const visionEnabled = modelStore.activeModelCaps.visionActive;

  // Resolver is the single source of truth for reasoning capability.
  // Pill is reachable whenever the model is not known to be non-reasoning
  // (fail-open on 'unknown' so remote + missed-local models are reachable).
  const reasoningCapability = resolveReasoningCapability(
    modelStore.activeModel,
    serverStore.remoteReasoning,
  );
  const thinkingSupported =
    !!modelStore.activeModel && reasoningCapability.isReasoning !== 'no';

  const [thinkingEnabled, setThinkingEnabled] = useState(true);
  const [storedEffort, setStoredEffort] = useState<string | undefined>(
    undefined,
  );
  const reasoningEffort = clampEffort(
    storedEffort,
    reasoningCapability.effortValues,
  );
  const activeSession = chatSessionStore.sessions.find(
    s => s.id === chatSessionStore.activeSessionId,
  );
  React.useEffect(() => {
    let cancelled = false;
    chatSessionStore.getCurrentCompletionSettings().then(settings => {
      if (!cancelled) {
        setThinkingEnabled(settings.enable_thinking ?? true);
        setStoredEffort(settings.reasoning?.effort);
      }
    });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [
    chatSessionStore.activeSessionId,
    activeSession?.settingsSource,
    activeSession?.completionSettings,
    chatSessionStore.newChatCompletionSettings,
    chatSessionStore.newChatThinkingOverride,
    chatSessionStore.newChatReasoningEffort,
    activePalId,
  ]);

  // Tool-compatibility one-time banner: when the active Pal declares
  // tools but the loaded model's jinja metadata signals no tool support
  // in any of its slots (see below), surface an inline warning.
  // Persisted per model id so the warning fires at most once.
  React.useEffect(() => {
    const palDeclaresTools =
      activePal?.pact?.talents !== undefined &&
      activePal.pact.talents.length > 0;
    if (!palDeclaresTools) {
      return;
    }
    const model = (modelStore.context as any)?.model;
    const modelId = modelStore.activeModelId;
    if (!model || !modelId) {
      return;
    }
    // Tool support surfaces in four independent places in llama.rn's
    // jinja metadata: defaultCaps.tools/toolCalls (model declares it
    // inline in the default template — Ministral, Llama 3.x, etc.) or
    // toolUse/toolUseCaps (separate tool-use template — Qwen3, etc.).
    // Any one is sufficient; only warn when all four are absent.
    const jinja = model.chatTemplates?.jinja;
    const hasToolSupport =
      !!jinja?.defaultCaps?.tools ||
      !!jinja?.defaultCaps?.toolCalls ||
      !!jinja?.toolUse ||
      !!jinja?.toolUseCaps;
    if (hasToolSupport) {
      return;
    }
    if (uiStore.hasWarnedToolCompat(modelId)) {
      return;
    }
    uiStore.setChatWarning({
      code: 'unknown',
      message: l10n.chat.toolCompatWarning,
      context: 'chat',
      recoverable: true,
      severity: 'warning',
      metadata: {modelId},
    });
    uiStore.markToolCompatWarned(modelId);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activePalId, modelStore.activeModelId, modelStore.context]);

  // Persist the on/off intent (and optional effort) onto both the local
  // enable_thinking flag and the reasoning carrier so the remote wire path
  // (the profile in src/api/servers/) and the local hook both see it.
  // Preserves pal overrides. No active session: stage on the new-chat
  // override field — the resolver applies it as the last layer and session
  // creation bakes it in, without touching newChatCompletionSettings.
  const persistReasoning = async (enabled: boolean, effort?: string) => {
    const currentSession = chatSessionStore.sessions.find(
      s => s.id === chatSessionStore.activeSessionId,
    );
    if (currentSession) {
      const resolvedSettings =
        await chatSessionStore.getCurrentCompletionSettings();
      await chatSessionStore.updateSessionCompletionSettings({
        ...resolvedSettings,
        enable_thinking: enabled,
        reasoning: {enabled, effort},
      });
    } else {
      runInAction(() => {
        chatSessionStore.newChatThinkingOverride = enabled;
        chatSessionStore.newChatReasoningEffort = effort;
      });
    }
  };

  // Simple on/off pill (effortless models): carries the on/off intent on the
  // reasoning carrier (effort undefined) so remote OFF is not a no-op.
  const handleThinkingToggle = async (enabled: boolean) => {
    await persistReasoning(enabled);
  };

  // Graded pill cycle: off -> values[0] -> ... -> values[n] -> off.
  const handleEffortCycle = async () => {
    const values = reasoningCapability.effortValues;
    if (values.length === 0) {
      return;
    }
    let nextEnabled: boolean;
    let nextEffort: string | undefined;
    if (!thinkingEnabled) {
      nextEnabled = true;
      nextEffort = values[0];
    } else {
      const idx = reasoningEffort ? values.indexOf(reasoningEffort) : -1;
      if (idx < 0 || idx >= values.length - 1) {
        nextEnabled = false;
        nextEffort = undefined;
      } else {
        nextEnabled = true;
        nextEffort = values[idx + 1];
      }
    }
    setThinkingEnabled(nextEnabled);
    setStoredEffort(nextEffort);
    await persistReasoning(nextEnabled, nextEffort);
  };

  // If the active pal is a video pal, show the video pal screen
  if (isVideoPal) {
    return <VideoPalScreen activePal={activePal} />;
  }

  const chatCovered = voiceModeStore.isFullViewOpen;

  // Otherwise, show the regular chat view
  return (
    <VoiceModeControlsContext.Provider value={voiceControls}>
      <View
        style={styles.chat}
        importantForAccessibility={chatCovered ? 'no-hide-descendants' : 'auto'}
        accessibilityElementsHidden={chatCovered}>
        <ChatView
          renderBubble={renderBubble}
          messages={chatSessionStore.currentSessionMessages}
          activePal={activePal}
          onSendPress={handleSendPress}
          onStopPress={handleStopPress}
          onEnsenarOrden={hayOrdenes() ? ensenarOrden : undefined}
          onPalSettingsSelect={handleOpenPalSheet}
          user={user}
          isStopVisible={modelStore.inferencing}
          isStreaming={modelStore.isStreaming}
          sendButtonVisibilityMode="always"
          showImageUpload={true}
          isVisionEnabled={visionEnabled}
          onVoiceModePress={voiceMode.requestEntry}
          inputProps={{
            showThinkingToggle: thinkingSupported,
            isThinkingEnabled: thinkingEnabled,
            onThinkingToggle: handleThinkingToggle,
            supportsEffort: reasoningCapability.supportsEffort,
            effortValues: reasoningCapability.effortValues,
            reasoningEffort,
            onEffortCycle: handleEffortCycle,
          }}
          textInputProps={{
            placeholder: !modelStore.engine
              ? modelStore.isContextLoading
                ? l10n.chat.loadingModel
                : hayOrdenes()
                  ? l10n.arka.placeholder
                  : l10n.chat.modelNotLoaded
              : l10n.chat.typeYourMessage,
          }}
        />
      </View>
      {voiceModeStore.isFullViewOpen && <VoiceModeView />}
      <VoiceSetupSheet
        isVisible={voiceMode.sheet?.kind === 'setup'}
        onClose={handleCloseVoiceSetup}
        onDone={voiceMode.setupDone}
      />
      <VoiceMemorySheet
        fit={voiceMode.sheet?.kind === 'memory' ? voiceMode.sheet.fit : null}
        chatModelName={modelStore.activeModel?.name ?? ''}
        voiceName={ttsStore.currentVoice?.name ?? ''}
        onClose={handleCloseVoiceMemory}
        onContinue={voiceMode.continueAnyway}
        onChooseSmallerModel={voiceMode.chooseSmallerModel}
      />
      {uiStore.chatWarning && (
        <ErrorSnackbar
          error={uiStore.chatWarning}
          onDismiss={() => uiStore.clearChatWarning()}
        />
      )}
      {modelStore.modelLoadError && (
        <ErrorSnackbar
          error={modelStore.modelLoadError}
          onDismiss={() => modelStore.clearModelLoadError()}
        />
      )}
      {activePal && (
        <PalSheet
          isVisible={isPalSheetVisible}
          onClose={handleClosePalSheet}
          pal={activePal}
        />
      )}
    </VoiceModeControlsContext.Provider>
  );
});

const styles = StyleSheet.create({
  chat: {
    flex: 1,
  },
});
