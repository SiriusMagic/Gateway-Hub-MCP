/** Lo que Android cuenta a las páginas de Arka, con sus formas. */
import nativa from '../specs/NativeArkaPaginas';

export type Canal = {
  /** null: la app no lo dice. */
  encendido: boolean | null;
  /** Solo la persona puede encenderlo, dentro de la app. */
  soloPersona: boolean;
  dias: number;
  queda: number;
  hasta: number;
  porque: '' | 'NEVER' | 'PERSON' | 'ARKA' | 'EXPIRED' | 'CLOCK' | 'UPDATED';
  donde: string;
  mensaje: string;
};

export type AppConectada = {
  paquete: string;
  nombre: string;
  version: string;
  estado: string;
  canal: Canal;
  problema: string;
  herramientas: Array<{nombre: string; detalle: string}>;
  /** Frases que se le pueden decir a Arka en el chat. */
  ejemplos: string[];
};

type Nombrada = {paquete: string; nombre: string};
export type Todas = {
  encendidas: boolean;
  hechas: Nombrada[];
  persona: Nombrada[];
  calladas: Nombrada[];
};

export type Memoria = {
  encendida: boolean;
  datos: Array<{id: string; texto: string}>;
  problema: '' | 'LLENA' | 'VACIO' | 'YA_ESTA';
};

export type Frases = {
  /** «Cuando diga esto, es esta orden.» */
  ensenadas: Array<{
    texto: string;
    intento: string;
    orden: string;
    app: string;
  }>;
  /** «Esto no es una orden.» */
  charla: string[];
  problema: string;
};
export type OrdenPosible = {intento: string; nombre: string; app: string};

const leer = async <T>(texto: Promise<string> | undefined): Promise<T> => {
  if (!texto) {
    throw new Error('Arka no está en este teléfono');
  }
  return JSON.parse(await texto);
};

export const apps = () => leer<AppConectada[]>(nativa?.apps());
export const conectar = (paquete: string, si: boolean) =>
  leer<Partial<Canal>>(nativa?.conectar(paquete, si));
export const conectarTodas = (si: boolean) =>
  leer<Todas>(nativa?.conectarTodas(si));
export const abrirApp = async (paquete: string, conexion = false) =>
  (await nativa?.abrir(paquete, conexion)) ?? false;

export const memoria = () => leer<Memoria>(nativa?.memoria());
export const encenderMemoria = (si: boolean) =>
  leer<Memoria>(nativa?.encenderMemoria(si));
/** Sin `id`, uno nuevo. */
export const guardarRecuerdo = (texto: string, id = '') =>
  leer<Memoria>(nativa?.guardarRecuerdo(id, texto));
/** Sin `id`, todos. */
export const olvidarRecuerdo = (id = '') =>
  leer<Memoria>(nativa?.olvidarRecuerdo(id));
/** Lo que se le cuenta al modelo del teléfono. Si falla, nada. */
export const memoriaParaElModelo = async (): Promise<string> => {
  try {
    return (await nativa?.memoriaParaElModelo()) ?? '';
  } catch {
    return '';
  }
};

export const frases = () => leer<Frases>(nativa?.frases());
export const ordenes = () => leer<OrdenPosible[]>(nativa?.ordenes());
export const ensenar = (texto: string, intento: string) =>
  leer<Frases>(nativa?.ensenar(texto, intento));
export const noEsOrden = (texto: string) =>
  leer<Frases>(nativa?.noEsOrden(texto));
/** Sin `intento`, una de las que no son órdenes. */
export const olvidarFrase = (texto: string, intento = '') =>
  leer<Frases>(nativa?.olvidarFrase(intento, texto));
