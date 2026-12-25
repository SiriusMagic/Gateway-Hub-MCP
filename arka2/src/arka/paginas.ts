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

/** Una pregunta a tu Workflow, a una hora. */
export type Tarea = {
  id: string;
  titulo: string;
  pregunta: string;
  hora: number;
  minuto: number;
  /** 1 es lunes; vacío, una sola vez. */
  dias: number[];
  encendida: boolean;
  ultimaVez: number;
  respuesta: string;
  siguiente: number;
  alMes: number;
};
export type Tareas = {
  tareas: Tarea[];
  problema: '' | 'TITLE' | 'PROMPT' | 'TIME' | 'PAST' | 'FULL';
};

export type Riesgo = 'OK' | 'WATCH' | 'HIGH';
export type Puerto = {
  puerto: number;
  nombre: string;
  riesgo: Riesgo;
  protocolo: string;
  /** Lo dijo el puerto; si no, es el habitual. */
  anunciado: boolean;
};
export type Seguridad = {
  apps: Array<{
    paquete: string;
    nombre: string;
    riesgo: Riesgo;
    entradas: Array<{tipo: string; donde: string}>;
    permisos: string[];
    avisos: Array<{codigo: string; detalle: string}>;
  }>;
  accesos: {
    total: number;
    rechazados: number;
    rechazadosHoy: number;
    alarma: boolean;
    sospechosos: Array<{de: string; veces: number}>;
    ultimos: Array<{
      app: string;
      cuando: number;
      de: string;
      que: string;
      motivo: string;
      rechazado: boolean;
    }>;
  };
  cierres: Array<{cuando: number; error: string; informe: string}>;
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

export const seguridad = () => leer<Seguridad>(nativa?.seguridad());
export const borrarCierres = async () => {
  await nativa?.borrarCierres();
};
/** Solo mira este teléfono (127.0.0.1); con `completo`, los 65 535. */
export const puertos = (completo: boolean) =>
  leer<Puerto[]>(nativa?.puertos(completo));
export const dejarDeMirar = () => nativa?.dejarDeMirar();

export const tareas = () => leer<Tareas>(nativa?.tareas());
/** Sin `id`, una nueva. */
export const guardarTarea = (
  tarea: Pick<Tarea, 'titulo' | 'pregunta' | 'hora' | 'minuto' | 'dias'> & {
    id?: string;
  },
) => leer<Tareas>(nativa?.guardarTarea(JSON.stringify(tarea)));
export const encenderTarea = (id: string, si: boolean) =>
  leer<Tareas>(nativa?.encenderTarea(id, si));
export const borrarTarea = (id: string) =>
  leer<Tareas>(nativa?.borrarTarea(id));
