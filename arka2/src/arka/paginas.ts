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
