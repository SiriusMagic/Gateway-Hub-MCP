import {useCallback, useContext} from 'react';

import {Alert} from 'react-native';

import Clipboard from '@react-native-clipboard/clipboard';

import {chatSessionStore, modelStore} from '../store';

import {noEsOrden} from '../arka/paginas';
import {L10nContext} from '../utils';
import {esFilaDeArka} from '../utils/arka';
import {derivedText} from '../utils/chat';
import {MessageType, User} from '../utils/types';

/**
 * Either a legacy `Text` message or an `AssistantTurn` row. Used by
 * Copy / TryAgain handlers — both shapes are first-class. Edit is
 * gated to `Text` only inside `handleEdit` (the single source of truth
 * for "edit disallowed on assistant_turn").
 */
type CopyableMessage = MessageType.Text | MessageType.AssistantTurn;

interface UseMessageActionsProps {
  user: User;
  messages: MessageType.Any[];
  handleSendPress: (message: MessageType.PartialText) => Promise<void>;
  setInputText?: (text: string) => void;
  setInputImages?: (images: string[]) => void;
}

export const useMessageActions = ({
  user,
  messages,
  handleSendPress,
  setInputText,
  setInputImages,
}: UseMessageActionsProps) => {
  const textos = useContext(L10nContext).arka.phrases;

  const handleCopy = useCallback((message: CopyableMessage) => {
    if (message.type !== 'text' && message.type !== 'assistant_turn') {
      return;
    }
    Clipboard.setString(derivedText(message).trim());
  }, []);

  const handleEdit = useCallback(
    async (message: CopyableMessage) => {
      // Edit is intentionally disallowed on assistant_turn — this is
      // the single source of truth (no store-level guard).
      if (message.type !== 'text' || message.author.id !== user.id) {
        return;
      }

      // Enter edit mode and set input text and images
      chatSessionStore.enterEditMode(message.id);
      if (message.metadata?.soloModelo) {
        chatSessionStore.marcarSoloModelo(
          chatSessionStore.activeSessionId,
          true,
        );
      }
      setInputText?.(message.text);
      setInputImages?.(message.imageUris || []);
    },
    [setInputText, setInputImages, user.id],
  );

  const handleTryAgain = useCallback(
    async (message: CopyableMessage, soloModelo = false) => {
      if (message.type !== 'text' && message.type !== 'assistant_turn') {
        return;
      }
      // Al elegir un modelo para algo que contestó Arka, contesta el modelo.
      // Lo que se compartió desde otra app tampoco se vuelve una orden al repetirlo.
      const conSuMarca = (dicho: MessageType.Text) =>
        soloModelo || dicho.metadata?.soloModelo
          ? {metadata: {soloModelo: true}}
          : {};

      // If it's the user's message (only Text rows can be authored by
      // the user), resubmit it.
      if (message.type === 'text' && message.author.id === user.id) {
        const messageText = message.text;
        const relatedImages = message.imageUris;

        await chatSessionStore.removeMessagesFromId(message.id, true);
        await handleSendPress({
          text: messageText,
          type: 'text',
          imageUris:
            relatedImages && relatedImages.length > 0
              ? relatedImages
              : undefined,
          ...conSuMarca(message),
        });
        return;
      }

      // Assistant message (Text or AssistantTurn) — find and resubmit
      // the last user message. The walk-back logic is index-based and
      // doesn't depend on assistant text content, so AssistantTurn
      // rows behave identically to legacy Text rows here.
      const messageIndex = messages.findIndex(msg => msg.id === message.id);
      const previousMessage = messages
        .slice(messageIndex + 1)
        .find(msg => msg.author.id === user.id && msg.type === 'text') as
        | MessageType.Text
        | undefined;

      if (previousMessage && previousMessage.text) {
        const messageText = previousMessage.text;
        const relatedImages = previousMessage.imageUris;
        await chatSessionStore.removeMessagesFromId(previousMessage.id, true);
        await handleSendPress({
          text: messageText,
          type: 'text',
          imageUris:
            relatedImages && relatedImages.length > 0
              ? relatedImages
              : undefined,
          ...conSuMarca(previousMessage),
        });
      }
    },
    [messages, handleSendPress, user.id],
  );

  const handleTryAgainWith = useCallback(
    async (modelId: string, message: CopyableMessage) => {
      if (modelId === modelStore.activeModelId) {
        await handleTryAgain(message, esFilaDeArka(message));
        return;
      }
      const model = modelStore.availableModels.find(m => m.id === modelId);
      if (model) {
        await modelStore.selectModel(model);
        await handleTryAgain(message, esFilaDeArka(message));
      }
    },
    [handleTryAgain],
  );

  /**
   * Lo que atendió Arka no era una orden: desde ahora esa frase va al modelo,
   * y si hay uno listo la contesta ya. Lo que Arka hizo no se deshace.
   */
  const handleNoEraOrden = useCallback(
    async (message: CopyableMessage) => {
      const desde = messages.findIndex(m => m.id === message.id);
      const dicho = messages
        .slice(desde)
        .find(m => m.author.id === user.id && m.type === 'text') as
        | MessageType.Text
        | undefined;
      if (desde < 0 || !dicho) {
        return;
      }
      const problema = await noEsOrden(dicho.text).then(
        f => f.problema,
        () => 'STORAGE',
      );
      if (problema) {
        Alert.alert(textos.notSaved);
        return;
      }
      if (modelStore.engine) {
        await handleTryAgain(dicho, true);
      } else {
        Alert.alert(textos.notAnOrder, textos.remembered);
      }
    },
    [messages, user.id, handleTryAgain, textos],
  );

  return {
    handleNoEraOrden,
    handleCopy,
    handleEdit,
    handleTryAgain,
    handleTryAgainWith,
  };
};
