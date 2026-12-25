import {Platform} from 'react-native';

import * as RNFS from '@dr.pogodin/react-native-fs';

import {downloadFile} from '../../../../net/descargas';
import {initWhisper} from 'whisper.rn';

import {
  ASR_MODEL_VERSION,
  ASR_PARENT_SUBDIR,
  ASR_TIERS,
  ASR_VERSION_SENTINEL_FILENAME,
} from '../../constants';
import {abrirCohere, type ContextoDeVoz} from '../cohere';
import type {
  AsrEngine,
  AsrFile,
  AsrProgressCallback,
  AsrTier,
  AsrTranscript,
} from '../../types';

// Whisper writes non-speech as bracketed tags such as "[Music]",
// "[BLANK_AUDIO]" or "(music)", and whisper.rn has no option to suppress them.
const NON_SPEECH_TAG = /\[[^\]]*\]|\([^)]*\)/g;

function stripNonSpeechTags(text: string): string {
  return text.replace(NON_SPEECH_TAG, ' ').replace(/\s+/g, ' ').trim();
}

/**
 * On-device ASR engine: whisper.rn / whisper.cpp GGML models, and Cohere
 * Transcribe through the same context shape (see ../cohere).
 *
 * Each tier (`base`/`small`/`large-turbo`) is an independent on-disk install
 * under `asr/<tier>/`, with its own version sentinel written as the final
 * download step so an interrupted download never reports installed. Install
 * truth lives on disk; no store flag mirrors it.
 *
 * Transcription runs entirely on-device: `initWhisper` loads the local GGML
 * model and `transcribeData` decodes a captured PCM buffer. The only network
 * call in this engine is the HuggingFace model download in `downloadModel`.
 */
export class WhisperAsrEngine implements AsrEngine {
  private context: ContextoDeVoz | null = null;
  private loadedTier: AsrTier | null = null;
  private loading: {tier: AsrTier; promise: Promise<ContextoDeVoz>} | null =
    null;
  // Bumped by release(); a load that finishes after a release frees its
  // context instead of keeping it.
  private generation = 0;
  private stopTranscription: (() => Promise<void>) | null = null;
  private inFlight: Promise<unknown> | null = null;
  // The decode in flight is for another app: the person's own one stops it.
  private inFlightLent = false;

  private getRoot(): string {
    return Platform.OS === 'ios'
      ? `${RNFS.LibraryDirectoryPath}/Application Support`
      : RNFS.DocumentDirectoryPath;
  }

  private getParentDir(): string {
    return `${this.getRoot()}/${ASR_PARENT_SUBDIR}`;
  }

  private getTierDir(tier: AsrTier): string {
    return `${this.getParentDir()}/${tier}`;
  }

  private getModelPath(tier: AsrTier): string {
    return `${this.getTierDir(tier)}/${ASR_TIERS[tier].modelFilename}`;
  }

  private getFiles(tier: AsrTier): AsrFile[] {
    const {files, modelFilename, modelUrl, estimatedBytes} = ASR_TIERS[tier];
    return (
      files ?? [{filename: modelFilename, url: modelUrl, bytes: estimatedBytes}]
    );
  }

  private getSentinelPath(tier: AsrTier): string {
    return `${this.getTierDir(tier)}/${ASR_VERSION_SENTINEL_FILENAME}`;
  }

  async isInstalled(tier: AsrTier): Promise<boolean> {
    try {
      for (const {filename} of this.getFiles(tier)) {
        if (!(await RNFS.exists(`${this.getTierDir(tier)}/${filename}`))) {
          return false;
        }
      }
      return this.isSentinelAtCurrentVersion(tier);
    } catch (err) {
      console.warn('[WhisperAsrEngine] isInstalled check failed:', err);
      return false;
    }
  }

  private async isSentinelAtCurrentVersion(tier: AsrTier): Promise<boolean> {
    try {
      const sentinelPath = this.getSentinelPath(tier);
      if (!(await RNFS.exists(sentinelPath))) {
        return false;
      }
      const raw = await RNFS.readFile(sentinelPath);
      const parsed = JSON.parse(raw) as {version?: unknown};
      return parsed.version === ASR_MODEL_VERSION;
    } catch (err) {
      console.warn('[WhisperAsrEngine] sentinel check failed:', err);
      return false;
    }
  }

  async reclaimLegacySpace(tier: AsrTier): Promise<void> {
    if (await this.isSentinelAtCurrentVersion(tier)) {
      return;
    }
    const tierDir = this.getTierDir(tier);
    if (await RNFS.exists(tierDir)) {
      await RNFS.unlink(tierDir).catch(() => {});
    }
  }

  async downloadModel(
    tier: AsrTier,
    onProgress?: AsrProgressCallback,
  ): Promise<void> {
    const total = ASR_TIERS[tier].estimatedBytes;
    const parentDir = this.getParentDir();
    const tierDir = this.getTierDir(tier);

    // Create parent `asr/` with iOS backup exclusion, then the tier dir.
    // RNFS ignores NSURLIsExcludedFromBackupKey on Android; the Android
    // exclusion lives in backup_rules XML.
    await RNFS.mkdir(parentDir, {NSURLIsExcludedFromBackupKey: true});
    await RNFS.mkdir(tierDir, {NSURLIsExcludedFromBackupKey: true});

    try {
      let before = 0;
      for (const file of this.getFiles(tier)) {
        const toFile = `${tierDir}/${file.filename}`;
        const result = await downloadFile({
          fromUrl: file.url,
          toFile,
          background: false,
          discretionary: false,
          cacheable: false,
          progressInterval: 500,
          progress: res => {
            const contentLength = res.contentLength || file.bytes;
            const done = Math.min(1, res.bytesWritten / contentLength);
            onProgress?.((before + done * file.bytes) / total);
          },
        }).promise;

        if (result.statusCode !== 200) {
          throw new Error(
            `Failed to download ${file.filename}: HTTP ${result.statusCode}`,
          );
        }
        if (
          file.sha256 &&
          (await RNFS.hash(toFile, 'sha256')).toLowerCase() !== file.sha256
        ) {
          throw new Error(`${file.filename} does not match its checksum`);
        }
        before += file.bytes;
      }

      // Version sentinel is the FINAL disk write: if the process is killed
      // before this, isInstalled() reports false and the download is cleanly
      // redone — an interrupted install never looks installed.
      await RNFS.writeFile(
        this.getSentinelPath(tier),
        JSON.stringify({version: ASR_MODEL_VERSION}),
      );

      onProgress?.(1);
    } catch (err) {
      try {
        if (await RNFS.exists(tierDir)) {
          await RNFS.unlink(tierDir);
        }
      } catch (cleanupErr) {
        console.warn(
          '[WhisperAsrEngine] partial-download cleanup failed:',
          cleanupErr,
        );
      }
      throw err;
    }
  }

  async deleteModel(tier: AsrTier): Promise<void> {
    try {
      if (this.loadedTier === tier) {
        await this.release();
      }
      const tierDir = this.getTierDir(tier);
      if (await RNFS.exists(tierDir)) {
        await RNFS.unlink(tierDir);
      }
    } catch (err) {
      console.warn('[WhisperAsrEngine] deleteModel failed:', err);
    }
  }

  private open(tier: AsrTier): Promise<ContextoDeVoz> {
    if (tier === 'cohere') {
      const [decoder, encoder] = this.getFiles(tier).map(
        ({filename}) => `${this.getTierDir(tier)}/${filename}`,
      );
      return abrirCohere(decoder!, encoder!);
    }
    return initWhisper({
      filePath: this.getModelPath(tier),
      // CoreML sidecar is an optional accelerator; absence degrades to the
      // GGUF CPU path. Falling back to CPU never blocks transcription.
      useCoreMLIos: Platform.OS === 'ios',
    });
  }

  private ensureContext(tier: AsrTier): Promise<ContextoDeVoz> {
    if (this.context && this.loadedTier === tier) {
      return Promise.resolve(this.context);
    }
    if (this.loading?.tier === tier) {
      return this.loading.promise;
    }
    const previous = this.loading?.promise;
    const generation = this.generation;
    const promise = (async () => {
      await previous?.catch(() => {});
      await this.releaseContext();
      const context = await this.open(tier);
      if (generation !== this.generation) {
        await context.release().catch(() => {});
        throw new Error('ASR context released while loading');
      }
      this.context = context;
      this.loadedTier = tier;
      return context;
    })();
    const loading = {tier, promise};
    this.loading = loading;
    promise
      .finally(() => {
        if (this.loading === loading) {
          this.loading = null;
        }
      })
      .catch(() => {});
    return promise;
  }

  /** Loads the `tier` context ahead of the first transcription. */
  async preload(tier: AsrTier): Promise<void> {
    await this.ensureContext(tier);
  }

  async transcribe(
    pcmBase64Int16: string,
    opts: {tier: AsrTier; language?: string; prompt?: string},
  ): Promise<AsrTranscript> {
    const {tier} = opts;
    if (!(await this.isInstalled(tier))) {
      throw new Error(`ASR model not installed for tier ${tier}`);
    }
    await this.reclaim();
    const context = await this.ensureContext(tier);
    await this.reclaim();
    // transcribeData decodes the buffer as signed 16-bit PCM, whatever
    // whisper.rn's own doc comment says.
    const {stop, promise} = context.transcribeData(pcmBase64Int16, {
      language: opts.language ?? 'auto',
      prompt: opts.prompt,
    });
    this.stopTranscription = stop;
    this.inFlight = promise;
    try {
      const result = await promise;
      return result.isAborted
        ? {text: '', language: ''}
        : {
            text: stripNonSpeechTags(result.result),
            language: result.language ?? '',
          };
    } finally {
      this.stopTranscription = null;
      if (this.inFlight === promise) {
        this.inFlight = null;
      }
    }
  }

  private async reclaim(): Promise<void> {
    if (this.inFlightLent) {
      await this.stopTranscription?.().catch(() => {});
      await this.inFlight?.catch(() => {});
    }
  }

  /**
   * Decodes another app's audio. Null when the engine is in use, or when the
   * person needed it meanwhile. Segment times are in ms.
   */
  async transcribeLent(
    pcmBase64Int16: string,
    tier: AsrTier,
  ): Promise<Array<[number, number, string]> | null> {
    if (this.inFlight || this.loading) {
      return null;
    }
    const context = await this.ensureContext(tier);
    if (this.inFlight || this.context !== context) {
      return null;
    }
    const {stop, promise} = context.transcribeData(pcmBase64Int16, {
      language: 'auto',
    });
    this.stopTranscription = stop;
    this.inFlight = promise;
    this.inFlightLent = true;
    try {
      const result = await promise;
      return result.isAborted
        ? null
        : result.segments
            .map(
              s =>
                [s.t0 * 10, s.t1 * 10, stripNonSpeechTags(s.text)] as [
                  number,
                  number,
                  string,
                ],
            )
            .filter(([, , text]) => text.length > 0);
    } finally {
      this.stopTranscription = null;
      this.inFlight = null;
      this.inFlightLent = false;
    }
  }

  async cancelTranscription(): Promise<void> {
    await this.stopTranscription?.();
  }

  /** Stops an in-flight decode and waits for it before freeing the context. */
  async release(): Promise<void> {
    this.generation++;
    this.loading = null;
    await this.stopTranscription?.().catch(() => {});
    await this.inFlight?.catch(() => {});
    await this.releaseContext();
  }

  private async releaseContext(): Promise<void> {
    const context = this.context;
    this.context = null;
    this.loadedTier = null;
    if (context) {
      try {
        await context.release();
      } catch (err) {
        console.warn('[WhisperAsrEngine] release failed:', err);
      }
    }
  }
}

export const whisperAsrEngine = new WhisperAsrEngine();
