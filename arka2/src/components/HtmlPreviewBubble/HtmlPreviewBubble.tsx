import React, {
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {Modal, ScrollView, Text, TouchableOpacity, View} from 'react-native';
import {SafeAreaProvider, SafeAreaView} from 'react-native-safe-area-context';
import {useIsFocused} from '@react-navigation/native';
import Clipboard from '@react-native-clipboard/clipboard';
import ReactNativeHapticFeedback from 'react-native-haptic-feedback';
import CodeHighlighter from 'react-native-code-highlighter';
import {atomOneDark} from 'react-syntax-highlighter/dist/esm/styles/hljs';

import {
  BrowserIcon,
  CloseIcon,
  CodeIcon,
  CopyIcon,
  ExpandIcon,
} from '../../assets/icons';
import {useTheme} from '../../hooks';
import VistaAislada from '../../specs/ArkaVistaAisladaNativeComponent';
import {L10nContext} from '../../utils';

import {codeHighlighterPreOverride, createStyles} from './styles';

const hapticOptions = {
  enableVibrateFallback: true,
  ignoreAndroidSystemSettings: false,
};

interface HtmlPreviewBubbleProps {
  html: string;
  title?: string;
}

/**
 * Enseña el HTML que escribió el modelo. El aislamiento entero (marco sin
 * origen, CSP, sin WebRTC y sin red) lo pone Android: ver `VistaAislada.kt`.
 * JavaScript solo corre a pantalla completa, que la persona abre, y se para al
 * salir del chat: en la fila no puede gastar batería.
 */
export const HtmlPreviewBubble: React.FC<HtmlPreviewBubbleProps> = ({
  html,
  title,
}) => {
  const theme = useTheme();
  const l10n = useContext(L10nContext);
  const isFocused = useIsFocused();
  const [fullscreen, setFullscreen] = useState(false);
  const [showCode, setShowCode] = useState(false);
  const [aviso, setAviso] = useState('');

  // Auto-dismiss the JS-enabled fullscreen modal when the user navigates
  // away from the chat screen so model-generated JS cannot keep running
  // off-screen. The collapsed in-row preview is already JS-disabled.
  useEffect(() => {
    if (!isFocused && fullscreen) {
      setFullscreen(false);
    }
  }, [isFocused, fullscreen]);

  const styles = useMemo(
    () =>
      createStyles({
        background: theme.colors.surface,
        border: theme.colors.outline,
        text: theme.colors.onSurface,
        headerBg: theme.colors.surfaceVariant,
        modalOverlay: theme.colors.background,
      }),
    [theme],
  );

  const displayTitle =
    title && title.length > 0 ? title : l10n.htmlPreview.defaultTitle;

  const copyHtml = useCallback(() => {
    ReactNativeHapticFeedback.trigger('impactLight', hapticOptions);
    Clipboard.setString(html);
  }, [html]);

  return (
    <View testID="html-preview-bubble">
      <View style={styles.container}>
        <View style={styles.header}>
          <Text style={styles.headerTitle} numberOfLines={1}>
            {displayTitle}
          </Text>
          <TouchableOpacity
            onPress={() => setShowCode(s => !s)}
            accessibilityRole="button"
            accessibilityLabel={
              showCode
                ? l10n.htmlPreview.showPreview
                : l10n.htmlPreview.showCode
            }
            testID="html-preview-toggle-code"
            hitSlop={8}
            style={styles.headerButton}>
            {showCode ? (
              <BrowserIcon
                stroke={theme.colors.onSurfaceVariant}
                width={18}
                height={18}
              />
            ) : (
              <CodeIcon
                stroke={theme.colors.onSurfaceVariant}
                width={18}
                height={18}
              />
            )}
          </TouchableOpacity>
          <TouchableOpacity
            onPress={copyHtml}
            accessibilityRole="button"
            accessibilityLabel={l10n.htmlPreview.copyHtml}
            testID="html-preview-copy"
            hitSlop={8}
            style={styles.headerButton}>
            <CopyIcon
              stroke={theme.colors.onSurfaceVariant}
              width={18}
              height={18}
            />
          </TouchableOpacity>
          <TouchableOpacity
            onPress={() => {
              setAviso('');
              setFullscreen(true);
            }}
            accessibilityRole="button"
            accessibilityLabel={l10n.htmlPreview.openFullscreen.replace(
              '{{title}}',
              displayTitle,
            )}
            testID="html-preview-bubble-collapsed"
            hitSlop={8}
            style={styles.headerButton}>
            <ExpandIcon
              stroke={theme.colors.onSurfaceVariant}
              width={18}
              height={18}
            />
          </TouchableOpacity>
        </View>
        {showCode ? (
          <ScrollView
            style={[styles.collapsedWebView, styles.codeSurface]}
            testID="html-preview-code">
            <CodeHighlighter
              hljsStyle={atomOneDark}
              language="html"
              textStyle={styles.codeText}
              scrollViewProps={{
                style: styles.codeInnerScroll,
                contentContainerStyle: styles.codeContent,
              }}
              customStyle={codeHighlighterPreOverride}>
              {html}
            </CodeHighlighter>
          </ScrollView>
        ) : (
          <VistaAislada
            html={html}
            conJavaScript={false}
            style={styles.collapsedWebView}
            testID="html-preview-webview"
          />
        )}
      </View>

      <Modal
        visible={fullscreen}
        animationType="slide"
        onRequestClose={() => setFullscreen(false)}
        // iOS Modal's default is portrait-only, which would lock the
        // fullscreen view to portrait even when the parent app is
        // already rotated. Mirror Info.plist (Portrait + Landscape on
        // iPhone, plus portrait-upside-down on iPad).
        supportedOrientations={[
          'portrait',
          'portrait-upside-down',
          'landscape',
        ]}
        testID="html-preview-modal">
        {/* Re-provide SafeAreaProvider: Modal renders in a separate view
            hierarchy on iOS and does not inherit insets from the app-level
            provider, so the top safe area would otherwise collapse to 0 and
            hide the Close button behind the notch/status bar. */}
        <SafeAreaProvider>
          <SafeAreaView
            style={styles.modalRoot}
            edges={['top', 'bottom', 'left', 'right']}>
            <View style={styles.modalHeader}>
              <Text style={styles.modalTitle} numberOfLines={1}>
                {displayTitle}
              </Text>
              <TouchableOpacity
                onPress={() => setShowCode(s => !s)}
                accessibilityRole="button"
                accessibilityLabel={
                  showCode
                    ? l10n.htmlPreview.showPreview
                    : l10n.htmlPreview.showCode
                }
                testID="html-preview-modal-toggle-code"
                hitSlop={8}
                style={styles.modalHeaderButton}>
                {showCode ? (
                  <BrowserIcon
                    stroke={theme.colors.onSurface}
                    width={22}
                    height={22}
                  />
                ) : (
                  <CodeIcon
                    stroke={theme.colors.onSurface}
                    width={22}
                    height={22}
                  />
                )}
              </TouchableOpacity>
              <TouchableOpacity
                onPress={copyHtml}
                accessibilityRole="button"
                accessibilityLabel={l10n.htmlPreview.copyHtml}
                testID="html-preview-modal-copy"
                hitSlop={8}
                style={styles.modalHeaderButton}>
                <CopyIcon
                  stroke={theme.colors.onSurface}
                  width={22}
                  height={22}
                />
              </TouchableOpacity>
              <TouchableOpacity
                onPress={() => setFullscreen(false)}
                accessibilityRole="button"
                accessibilityLabel={l10n.htmlPreview.closePreview}
                testID="html-preview-modal-close"
                hitSlop={8}
                style={styles.modalHeaderButton}>
                <CloseIcon
                  stroke={theme.colors.onSurface}
                  width={22}
                  height={22}
                />
              </TouchableOpacity>
            </View>
            {showCode ? (
              <ScrollView
                style={[styles.modalWebView, styles.codeSurface]}
                testID="html-preview-modal-code">
                <CodeHighlighter
                  hljsStyle={atomOneDark}
                  language="html"
                  textStyle={styles.codeText}
                  scrollViewProps={{
                    style: styles.codeInnerScroll,
                    contentContainerStyle: styles.codeContent,
                  }}
                  customStyle={codeHighlighterPreOverride}>
                  {html}
                </CodeHighlighter>
              </ScrollView>
            ) : (
              <>
                {aviso ? (
                  <Text style={styles.notice} testID="html-preview-notice">
                    {aviso === 'CAIDA'
                      ? l10n.htmlPreview.crashed
                      : l10n.htmlPreview.noScripts}
                  </Text>
                ) : null}
                <VistaAislada
                  html={html}
                  conJavaScript
                  onAviso={e => setAviso(e.nativeEvent.que)}
                  style={styles.modalWebView}
                  testID="html-preview-modal-webview"
                />
              </>
            )}
          </SafeAreaView>
        </SafeAreaProvider>
      </Modal>
    </View>
  );
};
