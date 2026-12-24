import {comprobarSalida} from './puerta';

/** Respuesta con estado de error, o fallo de red (`status` indefinido). */
export class HttpError extends Error {
  constructor(
    message: string,
    readonly url: string,
    readonly status?: number,
    readonly code?: 'timeout' | 'network',
  ) {
    super(message);
    this.name = 'HttpError';
  }
}

type Valor = string | number | boolean | undefined;

const ESPERA_MS = 30_000;

const conParametros = (url: string, params: Record<string, Valor>): string => {
  const pares = Object.entries(params)
    .filter(([, valor]) => valor !== undefined)
    .map(
      ([clave, valor]) =>
        `${encodeURIComponent(clave)}=${encodeURIComponent(String(valor))}`,
    );
  if (pares.length === 0) {
    return url;
  }
  return `${url}${url.includes('?') ? '&' : '?'}${pares.join('&')}`;
};

/** GET de JSON por la puerta de red. */
export async function getJson<T>(
  base: string,
  {
    params = {},
    headers,
    timeoutMs = ESPERA_MS,
  }: {
    params?: Record<string, Valor>;
    headers?: Record<string, string>;
    timeoutMs?: number;
  } = {},
): Promise<{data: T; headers: Headers}> {
  const url = conParametros(base, params);
  comprobarSalida(url);

  const control = new AbortController();
  const reloj = setTimeout(() => control.abort(), timeoutMs);
  try {
    const respuesta = await fetch(url, {headers, signal: control.signal});
    if (!respuesta.ok) {
      throw new HttpError(
        `Request failed with status code ${respuesta.status}`,
        url,
        respuesta.status,
      );
    }
    return {data: (await respuesta.json()) as T, headers: respuesta.headers};
  } catch (error) {
    if (error instanceof HttpError) {
      throw error;
    }
    throw control.signal.aborted
      ? new HttpError('Request timed out', url, undefined, 'timeout')
      : new HttpError(
          error instanceof Error ? error.message : String(error),
          url,
          undefined,
          'network',
        );
  } finally {
    clearTimeout(reloj);
  }
}
