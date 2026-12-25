/**
 * Las entradas a Arka que no son su icono: el botón rápido, los atajos y, desde
 * otra app, «Compartir con». Solo llevan al chat. Ninguna envía nada.
 */
import {makeAutoObservable, runInAction} from 'mobx';

import nativa, {type EntradaDeFuera} from '../specs/NativeArkaEntradas';

class Entradas {
  /** Lo que aún no ha atendido el chat. */
  pendiente: EntradaDeFuera | undefined = undefined;

  constructor() {
    makeAutoObservable(this);
  }

  async recoger(): Promise<void> {
    try {
      const entrada = await nativa?.tomar();
      if (entrada?.tipo) {
        runInAction(() => {
          this.pendiente = entrada;
        });
      }
    } catch (e) {
      console.warn('[arka] entrada:', e);
    }
  }

  /** Devuelve lo pendiente y lo olvida. */
  atender(): EntradaDeFuera | undefined {
    const entrada = this.pendiente;
    this.pendiente = undefined;
    return entrada;
  }

  /** Recoge lo que hubiera al abrirse y lo que llegue después. */
  escuchar(): () => void {
    const oye = nativa?.onEntrada(() => {
      this.recoger();
    });
    this.recoger();
    return () => oye?.remove();
  }
}

export const entradas = new Entradas();
