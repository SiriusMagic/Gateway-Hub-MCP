/**
 * «Revisar una app»: qué puede hacer una app instalada o un APK. Lo lee Android
 * (`Revisor.kt`), sin abrir la app y sin internet.
 */
import {makeAutoObservable, observable, runInAction, toJS} from 'mobx';

import {LocalCompletionEngine} from '../api/completionEngines';
import nativa from '../specs/NativeArkaRevisar';
import {modelStore} from '../store';

export type AppInstalada = {nombre: string; paquete: string};
export type Papel = {
  id: string;
  papel: string;
  /** Falso: Android no lo dijo. */
  sabe: boolean;
  apps: AppInstalada[];
};
export type Poder = {
  id: string;
  peso: 'CONTROL' | 'DELICADO' | 'NORMAL';
  frase: string;
  pruebas: string[];
  /** Ya lo tiene (solo se sabe de las instaladas). */
  concedido: boolean;
};
export type Revision = {
  id: number;
  archivo: string;
  bytes: number;
  sha256: string;
  nombre: string;
  paquete: string;
  version: string;
  codigo: number;
  sdkMinimo: number;
  sdkDestino: number;
  poderes: Poder[];
  senales: Array<{id: string; frase: string}>;
  notas: string[];
  faltas: string[];
  limite: string;
  activa: string[];
  instalada: string;
  mismaFirma: boolean | null;
  origen: string;
  firma: {
    esquemas: string[];
    /** Lo comprobó Android; null: no se sabe. */
    buena: boolean | null;
    certificados: Array<{huella: string; dueno: string; pruebas: boolean}>;
  };
  banderas: {
    depurable: boolean;
    soloPruebas: boolean;
    claro: boolean | null;
    copia: boolean;
    redPropia: boolean;
  };
  permisos: Array<{nombre: string; hasta: number; concedido: boolean}>;
  cuantosPermisos: number;
  componentes: Array<{
    tipo: string;
    nombre: string;
    abierto: boolean;
    permiso: string;
    apagado: boolean;
  }>;
  cuantosComponentes: number;
  abiertos: number;
  bibliotecas: Array<{nombre: string; abis: string[]}>;
  abis: string[];
  partes: string[];
  dentro: string[];
  archivos: number;
  clases: number;
  direcciones: number;
};
export type Lista = 'archivos' | 'clases' | 'direcciones';
export type Hallado = {total: number; filas: Array<{t: string; bytes: number}>};

export type NoContesta = 'SIN_MODELO' | 'OCUPADO' | 'FALLO';

const MAX_PREGUNTA = 500;
const MAX_RESPUESTA = 400;

/**
 * El informe va como dato y solo lleva frases de Arka: ni el nombre de la app ni
 * nada que haya escrito quien la hizo.
 */
const reglas = (ingles: boolean, informe: string) =>
  ingles
    ? `You answer a person's questions about one app, using only the REPORT below. The report says what the app may ask for, not what it does. If the answer is not in the report, say the report does not say it. Never say that the app is safe or that it is malicious. Do not invent anything. Answer in English, in a few plain sentences.\n\nREPORT\n${informe}`
    : `Contestas las preguntas de una persona sobre una app usando solo el INFORME de abajo. El informe dice lo que la app puede pedir, no lo que hace. Si la respuesta no está en el informe, di que el informe no lo dice. Nunca digas que la app es segura ni que es maliciosa. No inventes nada. Contesta en español, con pocas frases y palabras sencillas.\n\nINFORME\n${informe}`;

export const motivoDe = (e: unknown): string =>
  (e as {code?: string} | undefined)?.code ?? 'FALLO';

class Revisar {
  apps: AppInstalada[] | undefined = undefined;
  papeles: Papel[] | undefined = undefined;
  revision: Revision | undefined = undefined;
  mirando = false;
  /** La última pregunta al modelo. */
  charla: {pregunta: string; respuesta: string} | undefined = undefined;
  pensando = false;

  private parar: (() => void) | undefined = undefined;
  private vez = 0;

  constructor() {
    makeAutoObservable<this, 'parar' | 'vez'>(this, {
      apps: observable.ref,
      papeles: observable.ref,
      revision: observable.ref,
      charla: observable.ref,
      parar: false,
      vez: false,
    });
  }

  get hay(): boolean {
    return !!nativa;
  }

  private get n() {
    if (!nativa) {
      throw new Error('sin parte nativa');
    }
    return nativa;
  }

  /** Cada lista por su lado: si una falla, la otra se ve. */
  async cargar(): Promise<void> {
    const [apps, papeles] = await Promise.all([
      this.n.apps().catch(() => '[]'),
      this.n.activas().catch(() => '[]'),
    ]);
    runInAction(() => {
      this.apps = JSON.parse(apps);
      this.papeles = JSON.parse(papeles);
    });
  }

  /** La app que se nombró en el chat, o ''. */
  busca(dicho: string): Promise<string> {
    return this.n.busca(dicho);
  }

  archivo(uri: string): Promise<void> {
    return this.mirar(() => this.n.archivo(uri));
  }

  instalada(paquete: string): Promise<void> {
    return this.mirar(() => this.n.instalada(paquete));
  }

  private async mirar(leer: () => Promise<string>): Promise<void> {
    this.callar();
    const esta = ++this.vez;
    this.revision = undefined;
    this.charla = undefined;
    this.mirando = true;
    try {
      const r: Revision = JSON.parse(await leer());
      runInAction(() => {
        if (esta === this.vez) {
          this.revision = r;
        }
      });
    } catch (e) {
      // La paró la persona, o ya se mira otra.
      if (esta === this.vez && motivoDe(e) !== 'PARADO') {
        throw e;
      }
    } finally {
      runInAction(() => {
        if (esta === this.vez) {
          this.mirando = false;
        }
      });
    }
  }

  dejar(): void {
    this.vez++;
    this.mirando = false;
    this.n.parar();
  }

  /** De vuelta a la lista: de la app no queda nada. */
  salir(): void {
    this.callar();
    this.dejar();
    this.revision = undefined;
    this.charla = undefined;
    this.n.olvida().catch(() => {});
  }

  async lista(cual: Lista, texto: string, desde: number): Promise<Hallado> {
    if (!this.revision) {
      return {total: 0, filas: []};
    }
    return JSON.parse(await this.n.lista(this.revision.id, cual, texto, desde));
  }

  async texto(): Promise<string> {
    return this.revision ? this.n.texto(this.revision.id) : '';
  }

  get modeloListo(): boolean {
    return modelStore.engine instanceof LocalCompletionEngine;
  }

  /** Al modelo del teléfono, nunca a otro. Undefined: contestó (o se detuvo). */
  async preguntar(
    pregunta: string,
    ingles: boolean,
  ): Promise<NoContesta | undefined> {
    const {revision} = this;
    const pide = pregunta.trim().slice(0, MAX_PREGUNTA);
    if (!revision || !pide || this.pensando) {
      return undefined;
    }
    if (!this.modeloListo) {
      return 'SIN_MODELO';
    }
    const prestamo = modelStore.tryLendGeneration();
    if (!prestamo) {
      return 'OCUPADO';
    }
    const {engine, signal} = prestamo;
    const alto = () => {
      engine.stopCompletion().catch(() => {});
    };
    signal.addEventListener('abort', alto, {once: true});
    this.parar = () => prestamo.abort();
    this.pensando = true;
    this.charla = {pregunta: pide, respuesta: ''};
    // Si mientras tanto se cambia de app, esta respuesta no es de la nueva.
    const vale = () => this.revision?.id === revision.id && !signal.aborted;
    const pon = (respuesta: string) =>
      runInAction(() => {
        if (vale()) {
          this.charla = {pregunta: pide, respuesta};
        }
      });
    try {
      const informe = await this.n.paraElModelo(revision.id);
      if (signal.aborted) {
        return undefined;
      }
      const r = await engine.completion(
        {
          messages: [
            {role: 'system', content: reglas(ingles, informe)},
            {role: 'user', content: pide},
          ],
          temperature: 0.2,
          n_predict: MAX_RESPUESTA,
          stop: toJS(modelStore.activeModel?.stopWords),
          enable_thinking: false,
        },
        d => {
          if (d.content) {
            pon(d.content);
          }
        },
      );
      if (signal.aborted) {
        return undefined;
      }
      const dijo = (r.content || r.text || '').trim();
      // El informe no cabía en su memoria: lo que diga no vale.
      if (r.context_full || !dijo) {
        pon('');
        return 'FALLO';
      }
      pon(r.stopped_limit ? `${dijo}…` : dijo);
      return undefined;
    } catch (e) {
      console.warn('[arka] revisar:', e instanceof Error ? e.name : 'fallo');
      return signal.aborted ? undefined : 'FALLO';
    } finally {
      signal.removeEventListener('abort', alto);
      prestamo.end();
      runInAction(() => {
        this.parar = undefined;
        this.pensando = false;
      });
    }
  }

  callar(): void {
    this.parar?.();
  }
}

export const revisar = new Revisar();
