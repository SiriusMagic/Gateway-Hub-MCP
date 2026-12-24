/**
 * La única puerta de red del JavaScript de Arka.
 *
 * Dos condiciones para que algo salga:
 *  1. El destino está en la lista: Hugging Face y sus servidores de descarga,
 *     por HTTPS, solo para leer (GET o HEAD).
 *  2. Hay un permiso abierto por una acción de la persona: tener abierto el
 *     buscador de modelos o haber pedido una descarga. Nada sale al arrancar
 *     ni en segundo plano.
 *
 * `instalarPuerta()` cambia los `fetch`, `XMLHttpRequest` y `WebSocket`
 * globales, así que las bibliotecas pasan por aquí igual que el código propio.
 * La parte nativa (`red/NetGate.kt`) repite la comprobación del destino en
 * cada redirección; el JavaScript no ve las redirecciones.
 */
import {TurboModuleRegistry, type TurboModule} from 'react-native';

export type Motivo =
  | 'buscar-modelos'
  | 'descargar-modelo'
  | 'descargar-voz'
  | 'comprobar-modelo';

export class RedCerradaError extends Error {
  constructor(motivo: string) {
    super(`Red cerrada: ${motivo}`);
    this.name = 'RedCerradaError';
  }
}

interface ModuloPuerta extends TurboModule {
  setOpen(open: boolean): void;
}

const HOSTS = new Set(['huggingface.co', 'hf.co']);
const SUFIJOS = ['.huggingface.co', '.hf.co'];
const METODOS = new Set(['GET', 'HEAD']);

const permisos = new Map<symbol, Motivo>();
const nativa = TurboModuleRegistry.get<ModuloPuerta>('ArkaNetGate');

const avisarNativa = () => nativa?.setOpen(permisos.size > 0);

export const hayPermiso = (): boolean => permisos.size > 0;

/** Abre la puerta hasta que se llame a la función devuelta. */
export function abrirPermiso(motivo: Motivo): () => void {
  const clave = Symbol(motivo);
  permisos.set(clave, motivo);
  avisarNativa();
  return () => {
    if (permisos.delete(clave)) {
      avisarNativa();
    }
  };
}

/** Abre la puerta mientras dura `tarea`. Solo desde una acción de la persona. */
export async function conPermiso<T>(
  motivo: Motivo,
  tarea: () => Promise<T>,
): Promise<T> {
  const cerrar = abrirPermiso(motivo);
  try {
    return await tarea();
  } finally {
    cerrar();
  }
}

export function destinoPermitido(url: string): boolean {
  let destino: URL;
  try {
    destino = new URL(url);
  } catch {
    return false;
  }
  const host = destino.hostname.toLowerCase();
  return (
    destino.protocol === 'https:' &&
    !destino.username &&
    !destino.password &&
    (destino.port === '' || destino.port === '443') &&
    (HOSTS.has(host) || SUFIJOS.some(sufijo => host.endsWith(sufijo)))
  );
}

/** Metro y sus herramientas, solo en compilaciones de desarrollo. */
const esMetro = (url: string): boolean =>
  __DEV__ &&
  /^(https?|wss?):\/\/(localhost|127\.0\.0\.1|10\.0\.2\.2):/.test(url);

export function comprobarSalida(url: string, metodo = 'GET'): void {
  if (esMetro(url)) {
    return;
  }
  if (!destinoPermitido(url)) {
    throw new RedCerradaError('destino no permitido');
  }
  if (!METODOS.has(metodo.toUpperCase())) {
    throw new RedCerradaError('solo se permite leer');
  }
  if (!hayPermiso()) {
    throw new RedCerradaError('la persona no ha pedido nada de internet');
  }
}

const urlDe = (entrada: unknown): string =>
  typeof entrada === 'object' && entrada !== null && 'url' in entrada
    ? String((entrada as {url: unknown}).url)
    : String(entrada);

type Global = Record<'fetch' | 'XMLHttpRequest' | 'WebSocket', any>;

let instalada = false;

export function instalarPuerta(destino: Global = globalThis as any): void {
  if (instalada && destino === (globalThis as any)) {
    return;
  }
  instalada = instalada || destino === (globalThis as any);

  const fetchReal = destino.fetch;
  const XhrReal = destino.XMLHttpRequest;
  const WebSocketReal = destino.WebSocket;

  class XhrConPuerta extends XhrReal {
    open(metodo: string, url: string, ...resto: unknown[]) {
      comprobarSalida(String(url), metodo);
      return super.open(metodo, url, ...resto);
    }
  }

  function WebSocketConPuerta(url: string, ...resto: unknown[]) {
    if (!esMetro(String(url))) {
      throw new RedCerradaError('sin WebSocket');
    }
    return new WebSocketReal(url, ...resto);
  }
  Object.assign(WebSocketConPuerta, WebSocketReal);

  destino.XMLHttpRequest = XhrConPuerta;
  destino.WebSocket = WebSocketConPuerta;
  destino.fetch = async (entrada: unknown, opciones?: {method?: string}) => {
    const metodo =
      opciones?.method ??
      (entrada as {method?: string} | undefined)?.method ??
      'GET';
    comprobarSalida(urlDe(entrada), metodo);
    return fetchReal(entrada, opciones);
  };
}
