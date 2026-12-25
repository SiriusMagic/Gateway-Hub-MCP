/**
 * «Código»: los proyectos, la conversación de cada uno y el trabajo en marcha.
 * Los archivos y los puntos de retorno los guarda Android (`Taller.kt`).
 */
import {makeAutoObservable, observable, runInAction, toJS} from 'mobx';

import {LocalCompletionEngine} from '../../api/completionEngines';
import {MotorDelServidor, servidorStore} from '../servidor';
import nativa from '../../specs/NativeArkaCodigo';
import {modelStore} from '../../store';
import {acquireKeepAwake} from '../../utils/keepAwake';

import {
  trabajar,
  type Cambio,
  type Final,
  type Paso,
  type Trabajo,
  CONTEXTO_MINIMO,
} from './agente';

export type Ficha = {
  id: string;
  nombre: string;
  tocado: number;
  archivos: number;
  sinGuardar: boolean;
  danado: boolean;
};

export type Proyecto = {
  id: string;
  nombre: string;
  archivos: Array<{nombre: string; bytes: number}>;
  /** Las que se pueden ver, la principal primero. */
  paginas: string[];
  sinGuardar: boolean;
  sePuedeDeshacer: boolean;
  /** Al importar: lo que se dejó fuera. */
  saltados: string[];
};

export type PaginaJunta = {
  html: string;
  /** Lo que la página pide y no se carga: internet o archivos que no están. */
  faltan: string[];
  mapa: Array<[desde: number, archivo: string, linea: number]>;
};

/** Sin las líneas: en la conversación basta con cuánto cambió. */
export type Resumen = Omit<Cambio, 'lineas' | 'texto'>;

export type Mensaje =
  | {de: 'persona'; texto: string}
  | {
      de: 'arka';
      final: Final;
      cambios: Resumen[];
      fallidos: string[];
      dice: string;
    };

/** Por qué no se empezó. */
export type NoEmpieza = 'SIN_MODELO' | 'OCUPADO' | 'YA';

const MAX_MENSAJES = 60;
const MAX_LETRAS = 4000;

const leer = <T>(json: string): T => JSON.parse(json);

/** El motivo de un rechazo de `NativeArkaCodigo`. */
export const motivoDe = (e: unknown): {motivo: string; que: string} => {
  const {code, message} = (e ?? {}) as {code?: string; message?: string};
  return {motivo: code ?? 'FALLO', que: message ?? ''};
};

/** De la línea de la página junta al archivo y la línea de la persona. */
export const dondeEsta = (
  mapa: PaginaJunta['mapa'],
  linea: number,
): {archivo: string; linea: number} | undefined => {
  let mejor: PaginaJunta['mapa'][number] | undefined;
  for (const tramo of mapa) {
    if (tramo[0] <= linea && (!mejor || tramo[0] >= mejor[0])) {
      mejor = tramo;
    }
  }
  return linea > 0 && mejor
    ? {archivo: mejor[1], linea: linea - mejor[0] + mejor[2]}
    : undefined;
};

/** Lo que se le cuenta al modelo de un turno anterior: lo que pasó, no lo que dijo. */
const queHizo = (m: Mensaje | undefined): string => {
  if (!m || m.de !== 'arka') {
    return 'Nada.';
  }
  return m.cambios.length
    ? `Cambié: ${m.cambios.map(c => `${c.nombre} (${c.que})`).join(', ')}.`
    : m.dice || 'No cambié nada.';
};

class Codigo {
  proyectos: Ficha[] = [];
  proyecto: Proyecto | undefined = undefined;
  charla: Mensaje[] = [];
  /** El proyecto en el que trabaja el modelo, aunque se mire otro. */
  trabajandoEn: string | undefined = undefined;
  paso: Paso | undefined = undefined;
  /** El modelo quiere borrar este archivo y espera a la persona. */
  pregunta: string | undefined = undefined;
  /** Sube con cada cambio de los archivos: hay que volver a leerlos. */
  vez = 0;

  private responder: ((si: boolean) => void) | undefined = undefined;
  private parar: (() => void) | undefined = undefined;

  constructor() {
    makeAutoObservable<this, 'responder' | 'parar'>(this, {
      proyectos: observable.ref,
      proyecto: observable.ref,
      charla: observable.ref,
      paso: observable.ref,
      responder: false,
      parar: false,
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

  private pon(json: string): Proyecto {
    const p = leer<Proyecto>(json);
    runInAction(() => {
      if (this.proyecto?.id === p.id) {
        this.proyecto = p;
      }
      this.vez += 1;
    });
    return p;
  }

  async cargar(): Promise<void> {
    const lista = leer<Ficha[]>(await this.n.lista());
    runInAction(() => {
      this.proyectos = lista;
    });
  }

  private async entrar(json: string): Promise<Proyecto> {
    const p = leer<Proyecto>(json);
    const charla = await this.leerCharla(p.id);
    runInAction(() => {
      this.proyecto = p;
      this.charla = charla;
      this.vez += 1;
    });
    return p;
  }

  private async leerCharla(id: string): Promise<Mensaje[]> {
    try {
      const c = JSON.parse(await this.n.charla(id));
      return Array.isArray(c) ? c : [];
    } catch {
      return [];
    }
  }

  crear = async (nombre: string) => this.entrar(await this.n.crear(nombre));
  abrir = async (id: string) => this.entrar(await this.n.estado(id));
  importar = async (uri: string, carpeta: boolean, nombre: string) =>
    this.entrar(await this.n.importar(uri, carpeta, nombre));

  salir(): void {
    this.proyecto = undefined;
    this.charla = [];
  }

  borrar = async (id: string): Promise<void> => {
    if (this.trabajandoEn === id) {
      return;
    }
    await this.n.borrar(id);
    await this.cargar();
  };

  private get id(): string {
    return this.proyecto?.id ?? '';
  }

  leer = (nombre: string) => this.n.leer(this.id, nombre);
  renombrar = async (nombre: string) =>
    this.pon(await this.n.renombrar(this.id, nombre));
  quitar = async (nombre: string) => {
    await this.n.punto(this.id, nombre);
    return this.pon(await this.n.quitar(this.id, nombre));
  };
  deshacer = async () => this.pon(await this.n.deshacer(this.id));
  guardar = async () => this.pon(await this.n.guardar(this.id));
  descartar = async () => this.pon(await this.n.descartar(this.id));
  diferencias = async () => leer<Cambio[]>(await this.n.diferencias(this.id));
  pagina = async (entrada: string) =>
    leer<PaginaJunta>(await this.n.pagina(this.id, entrada));
  exportar = () => this.n.exportar(this.id);

  /** Contesta el teléfono servidor. */
  get enElServidor(): boolean {
    return modelStore.engine instanceof MotorDelServidor;
  }

  /** Cuánto recuerda el modelo que escribe. */
  get contexto(): number {
    return this.enElServidor
      ? servidorStore.estado.contexto
      : (modelStore.activeContextSettings?.n_ctx ?? 0);
  }

  /** El modelo de este teléfono, o el del servidor si recuerda bastante. */
  get modeloListo(): boolean {
    return this.enElServidor
      ? this.contexto >= CONTEXTO_MINIMO
      : modelStore.engine instanceof LocalCompletionEngine;
  }

  /** La persona contesta a `pregunta`. */
  contestar(si: boolean): void {
    this.responder?.(si);
  }

  private preguntar(nombre: string): Promise<boolean> {
    return new Promise(resolve => {
      runInAction(() => {
        this.pregunta = nombre;
        this.responder = si => {
          runInAction(() => {
            this.pregunta = undefined;
            this.responder = undefined;
          });
          resolve(si);
        };
      });
    });
  }

  detener(): void {
    this.parar?.();
  }

  private async anotar(id: string, ...nuevos: Mensaje[]): Promise<void> {
    const antes =
      this.proyecto?.id === id ? this.charla : await this.leerCharla(id);
    const charla = [...antes, ...nuevos].slice(-MAX_MENSAJES);
    runInAction(() => {
      if (this.proyecto?.id === id) {
        this.charla = charla;
      }
    });
    await this.n.ponerCharla(id, JSON.stringify(charla));
  }

  /**
   * Hace lo que pide la persona. Si no puede empezar lo dice y no toca nada; si
   * empieza, acaba siempre con una respuesta en la conversación.
   */
  async pedir(texto: string): Promise<NoEmpieza | undefined> {
    const p = this.proyecto;
    const pide = texto.trim().slice(0, MAX_LETRAS);
    if (!p || !pide) {
      return undefined;
    }
    if (this.trabajandoEn) {
      return 'YA';
    }
    if (!this.modeloListo) {
      return 'SIN_MODELO';
    }
    const prestamo = modelStore.tryLendGeneration();
    if (!prestamo) {
      return 'OCUPADO';
    }
    const {id} = p;
    const n = this.n;
    const antes = this.charla;
    const noMas = () => this.contestar(false);
    prestamo.signal.addEventListener('abort', noMas);
    this.trabajandoEn = id;
    this.parar = () => prestamo.abort();
    const suelta = acquireKeepAwake();
    let hecho: Trabajo | undefined;
    try {
      await n.punto(id, pide);
      await this.anotar(id, {de: 'persona', texto: pide});
      hecho = await trabajar({
        engine: prestamo.engine,
        signal: prestamo.signal,
        pide,
        archivos: p.archivos.map(a => a.nombre),
        antes: antes.flatMap((m, i) =>
          m.de === 'persona'
            ? [{pide: m.texto, hizo: queHizo(antes[i + 1])}]
            : [],
        ),
        contexto: this.contexto,
        stop: toJS(modelStore.activeModel?.stopWords),
        alPaso: paso =>
          runInAction(() => {
            this.paso = paso;
          }),
        manos: {
          usar: async (cual, datos) => {
            const r = leer<{bien: boolean; texto: string}>(
              await n.usar(id, cual, datos),
            );
            if (r.bien && cual !== 'read_file') {
              this.pon(await n.estado(id));
            }
            return r;
          },
          borrar: async nombre => {
            const {archivos} = leer<Proyecto>(await n.estado(id));
            const real = nombre.replace(/^\.\//, '');
            if (!archivos.some(a => a.nombre === real)) {
              return 'no_existe';
            }
            if (prestamo.signal.aborted || !(await this.preguntar(real))) {
              return 'no';
            }
            this.pon(await n.quitar(id, real));
            return 'borrado';
          },
          cambiados: async () => leer<Cambio[]>(await n.cambiados(id)),
        },
      });
    } catch (e) {
      console.warn('[arka] código:', e instanceof Error ? e.name : 'fallo');
    } finally {
      prestamo.signal.removeEventListener('abort', noMas);
      suelta();
      prestamo.end();
    }
    try {
      await this.anotar(id, {
        de: 'arka',
        final: hecho?.final ?? 'fallo',
        cambios: (hecho?.cambios ?? []).map(({nombre, que, mas, menos}) => ({
          nombre,
          que,
          mas,
          menos,
        })),
        fallidos: hecho?.fallidos ?? [],
        dice: (hecho?.dice ?? '').slice(0, MAX_LETRAS),
      });
      this.pon(await n.estado(id));
    } catch (e) {
      console.warn('[arka] código:', motivoDe(e).motivo);
    } finally {
      runInAction(() => {
        this.trabajandoEn = undefined;
        this.paso = undefined;
        this.parar = undefined;
      });
    }
    return undefined;
  }
}

export const codigo = new Codigo();
