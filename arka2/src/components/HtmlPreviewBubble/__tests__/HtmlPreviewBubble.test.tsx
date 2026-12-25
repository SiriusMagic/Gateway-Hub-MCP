import React from 'react';
import Clipboard from '@react-native-clipboard/clipboard';

import {fireEvent, render} from '../../../../jest/test-utils';
import {l10n} from '../../../locales';
import {HtmlPreviewBubble} from '../HtmlPreviewBubble';

describe('HtmlPreviewBubble', () => {
  const html = '<p>hello</p>';

  it('renders the collapsed bubble with the provided title', () => {
    const {getByText, getByTestId} = render(
      <HtmlPreviewBubble html={html} title="My Preview" />,
      {withNavigation: true},
    );
    expect(getByTestId('html-preview-bubble')).toBeTruthy();
    expect(getByTestId('html-preview-bubble-collapsed')).toBeTruthy();
    expect(getByText('My Preview')).toBeTruthy();
  });

  it('falls back to "Preview" when title is missing or empty', () => {
    const {getByText, rerender} = render(<HtmlPreviewBubble html={html} />, {
      withNavigation: true,
    });
    expect(getByText('Preview')).toBeTruthy();

    rerender(<HtmlPreviewBubble html={html} title="" />);
    expect(getByText('Preview')).toBeTruthy();
  });

  it('hands the raw html to the isolated view, without JavaScript in the row', () => {
    const {getByTestId} = render(<HtmlPreviewBubble html={html} />, {
      withNavigation: true,
    });
    const vista = getByTestId('html-preview-webview');
    // The isolation is Android's (DocumentoTest, VistaAisladaTest).
    expect(vista.props.html).toBe(html);
    expect(vista.props.conJavaScript).toBe(false);
  });

  it('says why the page has no scripts or stopped, and starts clean next time', () => {
    const {getByTestId, getByText, queryByTestId} = render(
      <HtmlPreviewBubble html={html} />,
      {withNavigation: true},
    );
    fireEvent.press(getByTestId('html-preview-bubble-collapsed'));
    expect(queryByTestId('html-preview-notice')).toBeNull();
    const avisa = (que: string) =>
      fireEvent(getByTestId('html-preview-modal-webview'), 'aviso', {
        nativeEvent: {que},
      });
    avisa('SIN_JS');
    expect(getByText(l10n.en.htmlPreview.noScripts)).toBeTruthy();
    avisa('CAIDA');
    expect(getByText(l10n.en.htmlPreview.crashed)).toBeTruthy();
    fireEvent.press(getByTestId('html-preview-modal-close'));
    fireEvent.press(getByTestId('html-preview-bubble-collapsed'));
    expect(queryByTestId('html-preview-notice')).toBeNull();
  });

  it('opens the fullscreen modal on press and closes it via the close button', () => {
    // In the jest RN mock, <Modal> renders its children only while visible.
    const {getByTestId, queryByTestId} = render(
      <HtmlPreviewBubble html={html} title="Modal Test" />,
      {withNavigation: true},
    );

    // Modal content is not visible initially.
    expect(queryByTestId('html-preview-modal-close')).toBeNull();
    expect(queryByTestId('html-preview-modal-webview')).toBeNull();

    fireEvent.press(getByTestId('html-preview-bubble-collapsed'));

    const closeBtn = getByTestId('html-preview-modal-close');
    expect(closeBtn).toBeTruthy();
    const modalWebView = getByTestId('html-preview-modal-webview');
    expect(modalWebView.props.conJavaScript).toBe(true);
    expect(modalWebView.props.html).toBe(html);

    fireEvent.press(closeBtn);
    expect(queryByTestId('html-preview-modal-close')).toBeNull();
  });

  it('copies the raw HTML (not the wrapped document) on copy press', () => {
    const setStringSpy = jest.spyOn(Clipboard, 'setString');
    const {getByTestId} = render(
      <HtmlPreviewBubble html={html} title="Copy Test" />,
      {withNavigation: true},
    );

    // Collapsed-header copy button
    fireEvent.press(getByTestId('html-preview-copy'));
    expect(setStringSpy).toHaveBeenLastCalledWith(html);

    // Fullscreen-modal copy button copies the same raw html
    fireEvent.press(getByTestId('html-preview-bubble-collapsed'));
    fireEvent.press(getByTestId('html-preview-modal-copy'));
    expect(setStringSpy).toHaveBeenLastCalledWith(html);
    expect(setStringSpy).toHaveBeenCalledTimes(2);

    setStringSpy.mockRestore();
  });

  it('toggles between rendered preview and raw HTML code', () => {
    const {getByTestId, queryByTestId} = render(
      <HtmlPreviewBubble html={html} title="Toggle Test" />,
      {withNavigation: true},
    );

    // Preview is shown by default.
    expect(getByTestId('html-preview-webview')).toBeTruthy();
    expect(queryByTestId('html-preview-code')).toBeNull();

    fireEvent.press(getByTestId('html-preview-toggle-code'));

    expect(getByTestId('html-preview-code')).toBeTruthy();
    expect(queryByTestId('html-preview-webview')).toBeNull();

    fireEvent.press(getByTestId('html-preview-toggle-code'));

    expect(getByTestId('html-preview-webview')).toBeTruthy();
    expect(queryByTestId('html-preview-code')).toBeNull();
  });
});
