/**
 * «Teléfono servidor»: otro teléfono de la persona, con Arka Servidor, escribe
 * y Arka lo enseña. La conexión, el código y el token son de Android (Kotlin):
 * aquí solo va el texto y lo que vuelve. Lo que contesta vale lo mismo que lo
 * de un modelo de este teléfono: es texto, y las herramientas que pida las
 * ejecuta Arka con sus confirmaciones de siempre.
 */
import {Alert} from 'react-native';

import {makeAutoObservable, runInAction} from 'mobx';

import {t} from '../locales';
import nativa, {type EstadoDelServidor} from '../specs/NativeArkaServidor';
import type {
  ApiCompletionParams,
  CompletionEngine,
  CompletionResult,
  CompletionStreamData,
  ToolCall,
} from '../utils/completionTypes';
import type {Translations} from '../locales/types';
import {reasoningBudgetTokens} from '../utils/reasoningBudget';

const NINGUNO: EstadoDelServidor = {
  emparejado: false,
  nombre: '',
  modelo: '',
  contexto: 0,
  directo: false,
};

class ServidorStore {
  estado: EstadoDelServidor = NINGUNO;

  constructor() {
    makeAutoObservable(this);
  }

  /** Hay parte nativa (en iOS y en las pruebas no). */
  get hay(): boolean {
    return !!nativa;
  }

  private poner(estado: EstadoDelServidor): EstadoDelServidor {
    this.estado = estado;
    return estado;
  }

  /** Solo lo guardado: no se conecta. */
  async cargar(): Promise<EstadoDelServidor> {
    const estado = (await nativa?.estado()) ?? NINGUNO;
    return runInAction(() => this.poner(estado));
  }

  /** Ya no se usa: la red directa, si la hay, se suelta en el acto. */
  soltar(): void {
    nativa?.soltar();
  }

  /** Pregunta al otro teléfono. Falla con el motivo. */
  async mirar(): Promise<EstadoDelServidor> {
    if (!nativa) {
      throw new Error('NO_EMPAREJADO');
    }
    const estado = await nativa.mirar();
    return runInAction(() => this.poner(estado));
  }
}

export const servidorStore = new ServidorStore();

/** El nombre del fallo que dio Android, y nada más. */
export const motivoDelServidor = (error: unknown): string => {
  const dicho = error instanceof Error ? error.message : '';
  return /^[A-Z_]{2,16}$/.test(dicho) ? dicho : 'RESPUESTA';
};

export const falloDelServidor = (
  motivo: string,
  l10n: Translations,
): string => {
  const f = l10n.arka.server.failures;
  return f[motivo as keyof typeof f] ?? f.RESPUESTA;
};

/** Un modelo de este teléfono, por si el otro no contesta. */
export interface OtroModelo {
  nombre: string;
  usar: () => void;
}

/** Lo que entiende el motor del otro teléfono; el resto de ajustes no va. */
const AJUSTES = [
  'temperature',
  'top_p',
  'top_k',
  'min_p',
  'typical_p',
  'xtc_threshold',
  'xtc_probability',
  'penalty_repeat',
  'penalty_freq',
  'penalty_present',
  'penalty_last_n',
  'n_predict',
  'seed',
  'enable_thinking',
  'tools',
  'tool_choice',
  'parallel_tool_calls',
] as const;

/** Solo el texto: una imagen no sale. */
const soloTexto = (content: unknown): string =>
  typeof content === 'string'
    ? content
    : Array.isArray(content)
      ? content
          .filter(parte => parte?.type === 'text')
          .map(parte => parte.text)
          .join('\n')
      : '';

export const peticion = (
  params: ApiCompletionParams,
  contexto: number,
): string => {
  const todo = params as unknown as Record<string, unknown>;
  const p: Record<string, unknown> = {};
  for (const k of AJUSTES) {
    if (todo[k] !== undefined && todo[k] !== null) {
      p[k] = todo[k];
    }
  }
  if (params.enable_thinking) {
    const tope = reasoningBudgetTokens(contexto || undefined);
    if (tope) {
      p.reasoning_budget_tokens = tope;
    }
  }
  if (params.stop) {
    p.stop = params.stop;
  }
  p.messages = (params.messages ?? []).map(m => {
    const {role, content, reasoning_content, tool_calls, tool_call_id, name} =
      m as unknown as Record<string, unknown>;
    return {
      role,
      content: soloTexto(content),
      reasoning_content,
      tool_calls,
      tool_call_id,
      name,
    };
  });
  return JSON.stringify(p);
};

const numero = (n: unknown): number | undefined =>
  typeof n === 'number' && Number.isFinite(n) && n >= 0 ? n : undefined;
const texto = (s: unknown): string => (typeof s === 'string' ? s : '');

const lista = (l: unknown): ToolCall[] =>
  Array.isArray(l)
    ? l
        .filter(x => typeof x?.function?.name === 'string')
        .map((x, i) => ({
          type: 'function' as const,
          id: texto(x.id) || `s${i}`,
          function: {
            name: x.function.name,
            arguments: texto(x.function.arguments) || '{}',
          },
        }))
    : [];

/** Lo que dijo al acabar, en la forma en que lo cuenta el motor de aquí. */
export const resultado = (dicho: string): CompletionResult => {
  const fin = JSON.parse(dicho) as Record<string, unknown>;
  const content = texto(fin.content);
  const llamadas = lista(fin.tool_calls);
  const leidos = numero(fin.leidos) ?? 0;
  const guardados = numero(fin.guardados) ?? 0;
  const escritos = numero(fin.escritos) ?? 0;
  const leerMs = numero(fin.leer_ms);
  const escribirMs = numero(fin.escribir_ms);
  return {
    text: content,
    content,
    reasoning_content: texto(fin.reasoning_content) || undefined,
    tool_calls: llamadas.length ? llamadas : undefined,
    tokens_evaluated: leidos + guardados,
    tokens_predicted: escritos,
    timings: {
      prompt_n: leidos,
      cache_n: guardados,
      prompt_ms: leerMs,
      predicted_n: escritos,
      predicted_ms: escribirMs,
      predicted_per_second: escribirMs
        ? (escritos * 1000) / escribirMs
        : undefined,
    },
    stopped_limit: fin.motivo === 'limite' ? 1 : 0,
    context_full: fin.motivo === 'contexto',
    interrupted: fin.motivo === 'parado',
  };
};

let pedidos = 0;

/** El motor del chat y de Código cuando contesta el otro teléfono. */
export class MotorDelServidor implements CompletionEngine {
  private turno = 0;

  constructor(
    private l10n: () => Translations,
    private otro: () => OtroModelo | undefined,
  ) {}

  async completion(
    params: ApiCompletionParams,
    callback?: (data: CompletionStreamData) => void,
  ): Promise<CompletionResult> {
    if (!nativa) {
      throw new Error(falloDelServidor('NO_EMPAREJADO', this.l10n()));
    }
    const turno = ++this.turno;
    const id = `s${++pedidos}`;
    let content = '';
    let razona = '';
    let llamadas: ToolCall[] = [];
    const oye = nativa.onTrozo(trozo => {
      if (trozo.id !== id || !trozo.texto || turno !== this.turno) {
        return;
      }
      let d: {c?: unknown; r?: unknown; h?: unknown};
      try {
        d = JSON.parse(trozo.dice);
      } catch {
        return;
      }
      content += texto(d.c);
      razona += texto(d.r);
      if (Array.isArray(d.h)) {
        llamadas = sumar(llamadas, d.h);
      }
      callback?.({
        token: texto(d.c),
        content,
        reasoning_content: razona || undefined,
        tool_calls: llamadas.length ? llamadas : undefined,
        accumulated_text: content,
      });
    });
    const interrumpido = (): CompletionResult => ({
      text: content,
      content,
      reasoning_content: razona || undefined,
      interrupted: true,
    });
    try {
      const fin = await nativa.generar(
        id,
        peticion(params, servidorStore.estado.contexto),
      );
      return turno === this.turno ? resultado(fin) : interrumpido();
    } catch (e) {
      const motivo = motivoDelServidor(e);
      if (turno !== this.turno || motivo === 'CUT') {
        return interrumpido();
      }
      if (motivo === 'CONTEXTO') {
        // Lo mismo que dice el motor de aquí: el chat ya sabe explicarlo.
        throw new Error('Context is full');
      }
      throw new Error(this.avisar(motivo));
    } finally {
      oye.remove();
      servidorStore.cargar().catch(() => {});
    }
  }

  /** Lo dice y ofrece el modelo de aquí. Nunca cambia sin que se toque. */
  private avisar(motivo: string): string {
    const l10n = this.l10n();
    const textos = l10n.arka.server;
    const dice = falloDelServidor(motivo, l10n);
    const otro = this.otro();
    Alert.alert(
      t(textos.fell, {name: servidorStore.estado.nombre}),
      otro ? `${dice}\n\n${textos.fellOffer}` : dice,
      otro
        ? [
            {text: textos.close, style: 'cancel'},
            {text: t(textos.useHere, {name: otro.nombre}), onPress: otro.usar},
          ]
        : [{text: textos.close}],
    );
    return dice;
  }

  async stopCompletion(): Promise<void> {
    this.turno++;
    nativa?.cortar();
  }
}

/** Las herramientas llegan a trozos: `{i, n?, a}`. */
const MAX_LLAMADAS = 32;
const sumar = (antes: ToolCall[], trozos: unknown[]): ToolCall[] => {
  const ahora = [...antes];
  for (const x of trozos as {i?: unknown; n?: unknown; a?: unknown}[]) {
    const i = numero(x?.i);
    if (i === undefined || !Number.isInteger(i) || i >= MAX_LLAMADAS) {
      continue;
    }
    while (ahora.length <= i) {
      ahora.push({
        type: 'function',
        id: `s${ahora.length}`,
        function: {name: '', arguments: ''},
      });
    }
    const f = ahora[i].function;
    ahora[i] = {
      ...ahora[i],
      function: {
        name: f.name + texto(x.n),
        arguments: f.arguments + texto(x.a),
      },
    };
  }
  return ahora;
};
