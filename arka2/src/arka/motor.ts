/**
 * El modelo del teléfono, prestado a las apps de la familia (Notas). La persona
 * va primero: si está usando el modelo o la voz, se dice que no en el acto, y si
 * escribe a medias, el préstamo se corta. Lo pedido es texto: no entra en el
 * chat, no llega a Arka como orden y no se guarda. «Tu Workflow» no se presta.
 */
import {toJS} from 'mobx';

import nativa, {type PedidoDeTexto} from '../specs/NativeArkaMotor';
import {LocalCompletionEngine} from '../api/completionEngines';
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

export function prestarMotor(): () => void {
  if (!nativa) {
    return () => {};
  }
  const oyen = [
    nativa.onTexto(p => {
      escribir(p);
    }),
    nativa.onPara(id => alParar.get(id)?.()),
  ];
  nativa.escuchando();
  return () => oyen.forEach(o => o.remove());
}
