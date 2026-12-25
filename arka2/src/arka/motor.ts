/**
 * El modelo del teléfono, prestado a las apps de la familia (Notas y Grabadora). La persona
 * va primero: si está usando el modelo o la voz, se dice que no en el acto, y si
 * escribe a medias, el préstamo se corta. Lo pedido es texto: no entra en el
 * chat, no llega a Arka como orden y no se guarda. «Tu Workflow» no se presta.
 */
import {toJS} from 'mobx';

import nativa, {
  type PedidoDeDictado,
  type PedidoDeTexto,
} from '../specs/NativeArkaMotor';
import {LocalCompletionEngine} from '../api/completionEngines';
import {whisperAsrEngine} from '../services/asr';
import {asrStore, modelStore, voiceModeStore} from '../store';

type Motivo = 'OCUPADO' | 'SIN_MODELO' | 'FALLO';

const alParar = new Map<string, () => void>();

/** La persona está hablando con Arka. */
const vozEnUso = () =>
  voiceModeStore.isOpen || !['idle', 'error'].includes(asrStore.captureState);

async function escribir(p: PedidoDeTexto): Promise<void> {
  const no = (motivo: Motivo) => nativa?.rechazar(p.id, motivo);
  if (!(modelStore.engine instanceof LocalCompletionEngine)) {
    return no('SIN_MODELO');
  }
  const prestamo = vozEnUso() ? null : modelStore.tryLendGeneration();
  if (!prestamo) {
    return no('OCUPADO');
  }
  const {engine, signal} = prestamo;
  const parar = () => {
    engine.stopCompletion().catch(() => {});
  };
  signal.addEventListener('abort', parar, {once: true});
  alParar.set(p.id, () => prestamo.abort());
  try {
    const nombre = modelStore.activeModel?.name ?? '';
    if (!(await nativa?.aceptar(p.id)) || signal.aborted) {
      return no('OCUPADO');
    }
    const r = await engine.completion({
      messages: [
        {role: 'system', content: p.sistema},
        {role: 'user', content: p.usuario},
      ],
      temperature: p.temperatura,
      n_predict: p.limite,
      stop: toJS(modelStore.activeModel?.stopWords),
      enable_thinking: false,
    });
    if (signal.aborted) {
      return no('OCUPADO');
    }
    // Un texto a medias no vale para sustituir una nota.
    if (r.stopped_limit || r.context_full || r.interrupted) {
      return no('FALLO');
    }
    nativa?.contestar(p.id, r.content || r.text, nombre);
  } catch (e) {
    console.warn('[arka] motor:', e instanceof Error ? e.name : 'fallo');
    no(signal.aborted ? 'OCUPADO' : 'FALLO');
  } finally {
    alParar.delete(p.id);
    signal.removeEventListener('abort', parar);
    prestamo.end();
  }
}

/**
 * Tras un rato sin más audio, el modelo de voz no se queda en memoria. Lo cuenta
 * Android: con Arka en segundo plano, los relojes de aquí están parados.
 */
const SUELTA_MS = 15_000;

async function dictar(p: PedidoDeDictado): Promise<void> {
  const no = (motivo: Motivo) => nativa?.rechazar(p.id, motivo);
  nativa?.noAvisar('voz');
  if (!asrStore.isSelectedTierReady) {
    return no('SIN_MODELO');
  }
  if (vozEnUso() || modelStore.isGenerationBusy) {
    return no('OCUPADO');
  }
  let parado = false;
  let empezado = false;
  alParar.set(p.id, () => {
    parado = true;
    if (empezado) {
      whisperAsrEngine.cancelTranscription().catch(() => {});
    }
  });
  try {
    // Chat y voz a la vez pueden no caber: antes que cerrar Arka, no se presta.
    if ((await asrStore.captureMemoryFit()).status !== 'fits' || vozEnUso()) {
      return no('OCUPADO');
    }
    if (!(await nativa?.aceptar(p.id)) || parado) {
      return;
    }
    if (!p.audio) {
      nativa?.contestar(p.id, '', '[]');
      return;
    }
    empezado = true;
    const trozos = await whisperAsrEngine.transcribeLent(
      p.audio,
      asrStore.selectedTier,
    );
    if (trozos) {
      nativa?.contestar(p.id, '', JSON.stringify(trozos));
    } else {
      no('OCUPADO');
    }
  } catch (e) {
    console.warn('[arka] dictado:', e instanceof Error ? e.name : 'fallo');
    no('FALLO');
  } finally {
    alParar.delete(p.id);
    nativa?.avisarLuego('voz', SUELTA_MS);
  }
}

export function prestarMotor(): () => void {
  if (!nativa) {
    return () => {};
  }
  const oyen = [
    nativa.onTexto(p => {
      escribir(p);
    }),
    nativa.onDictado(p => {
      dictar(p);
    }),
    nativa.onSoltar(({que}) => {
      if (que === 'voz' && !vozEnUso()) {
        whisperAsrEngine.release().catch(() => {});
      }
    }),
    nativa.onPara(id => alParar.get(id)?.()),
  ];
  // Cuando ya se sabe qué modelos de voz hay: puede quedar trabajo de antes.
  asrStore.whenReconciled().finally(() => nativa?.escuchando());
  return () => {
    nativa?.noAvisar('voz');
    oyen.forEach(o => o.remove());
  };
}
