/**
 * «Revisar una app»: qué puede hacer una app instalada o un APK. Lo lee Android
 * (`Revisor.kt`), sin abrir la app y sin internet.
 */
import {makeAutoObservable, observable, runInAction} from 'mobx';

import nativa from '../specs/NativeArkaRevisar';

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

export const motivoDe = (e: unknown): string =>
  (e as {code?: string} | undefined)?.code ?? 'FALLO';

class Revisar {
  apps: AppInstalada[] | undefined = undefined;
  papeles: Papel[] | undefined = undefined;
  revision: Revision | undefined = undefined;
  mirando = false;

  private vez = 0;

  constructor() {
    makeAutoObservable<this, 'vez'>(this, {
      apps: observable.ref,
      papeles: observable.ref,
      revision: observable.ref,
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
    const esta = ++this.vez;
    this.revision = undefined;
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
    this.dejar();
    this.revision = undefined;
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
}

export const revisar = new Revisar();
