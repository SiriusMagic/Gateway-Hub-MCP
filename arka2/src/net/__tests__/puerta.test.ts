type Puerta = typeof import('../puerta');

const HF = 'https://huggingface.co/api/models';

/** Una puerta recién cargada: sin el permiso que abre la preparación común. */
const puertaNueva = (): Puerta => {
  let puerta!: Puerta;
  jest.isolateModules(() => {
    puerta = require('../puerta');
  });
  return puerta;
};

const conDev = (dev: boolean, tarea: () => void) => {
  const antes = (globalThis as any).__DEV__;
  (globalThis as any).__DEV__ = dev;
  try {
    tarea();
  } finally {
    (globalThis as any).__DEV__ = antes;
  }
};

describe('destinoPermitido', () => {
  const {destinoPermitido} = puertaNueva();

  it.each([
    HF,
    'https://hf.co/x',
    'https://cdn-lfs-us-1.huggingface.co/x',
    'https://cas-bridge.xethub.hf.co/x',
    'https://HuggingFace.co:443/x',
  ])('deja pasar %s', url => {
    expect(destinoPermitido(url)).toBe(true);
  });

  it.each([
    'http://huggingface.co/x',
    'https://huggingface.co:8443/x',
    'https://huggingface.co.example.com/x',
    'https://malhuggingface.co/x',
    'https://huggingface.co@example.com/x',
    'https://usuario:clave@huggingface.co/x',
    'https://example.com/?u=https://huggingface.co',
    'https://palshub.ai/api',
    'http://192.168.1.41:8080',
    'file:///data/x',
    'huggingface.co',
    '',
  ])('cierra %s', url => {
    expect(destinoPermitido(url)).toBe(false);
  });
});

describe('comprobarSalida', () => {
  it('no deja salir nada al arrancar, ni a Hugging Face', () => {
    const {comprobarSalida, RedCerradaError} = puertaNueva();
    expect(() => comprobarSalida(HF)).toThrow(RedCerradaError);
  });

  it('abre mientras quede algún permiso y cierra una sola vez por cada uno', () => {
    const {abrirPermiso, comprobarSalida, hayPermiso} = puertaNueva();
    const cerrarUno = abrirPermiso('buscar-modelos');
    const cerrarOtro = abrirPermiso('descargar-modelo');
    cerrarUno();
    cerrarUno();
    expect(() => comprobarSalida(HF)).not.toThrow();
    cerrarOtro();
    expect(hayPermiso()).toBe(false);
    expect(() => comprobarSalida(HF)).toThrow();
  });

  it('con permiso sigue sin aceptar otros destinos ni escrituras', () => {
    const {abrirPermiso, comprobarSalida} = puertaNueva();
    abrirPermiso('buscar-modelos');
    expect(() => comprobarSalida('https://example.com')).toThrow();
    expect(() => comprobarSalida(HF, 'POST')).toThrow();
    expect(() => comprobarSalida(HF, 'head')).not.toThrow();
  });

  it('conPermiso cierra también cuando la tarea falla', async () => {
    const {conPermiso, hayPermiso} = puertaNueva();
    await expect(
      conPermiso('descargar-voz', async () => {
        expect(hayPermiso()).toBe(true);
        throw new Error('corte');
      }),
    ).rejects.toThrow('corte');
    expect(hayPermiso()).toBe(false);
  });

  it('solo la compilación de desarrollo habla con Metro', () => {
    const {comprobarSalida} = puertaNueva();
    conDev(true, () =>
      expect(() => comprobarSalida('http://localhost:8081/x')).not.toThrow(),
    );
    conDev(false, () =>
      expect(() => comprobarSalida('http://localhost:8081/x')).toThrow(),
    );
  });
});

describe('instalarPuerta', () => {
  const montar = () => {
    const puerta = puertaNueva();
    const abrir = jest.fn();
    const fetchReal = jest.fn().mockResolvedValue('respuesta');
    const destino: any = {
      fetch: fetchReal,
      XMLHttpRequest: class {
        open(...datos: unknown[]) {
          abrir(...datos);
        }
      },
      WebSocket: jest.fn(),
    };
    const WebSocketReal = destino.WebSocket;
    puerta.instalarPuerta(destino);
    return {puerta, destino, abrir, fetchReal, WebSocketReal};
  };

  it('para fetch antes de tocar la red y lo deja pasar con permiso', async () => {
    const {puerta, destino, fetchReal} = montar();
    await expect(destino.fetch(HF)).rejects.toThrow('Red cerrada');
    expect(fetchReal).not.toHaveBeenCalled();

    puerta.abrirPermiso('buscar-modelos');
    await expect(destino.fetch({url: HF})).resolves.toBe('respuesta');
    await expect(destino.fetch({url: HF, method: 'POST'})).rejects.toThrow();
    await expect(destino.fetch(HF, {method: 'PUT'})).rejects.toThrow();
    await expect(destino.fetch('https://example.com')).rejects.toThrow();
    expect(fetchReal).toHaveBeenCalledTimes(1);
  });

  it('para XMLHttpRequest al abrir', () => {
    const {puerta, destino, abrir} = montar();
    expect(() => new destino.XMLHttpRequest().open('GET', HF)).toThrow();
    puerta.abrirPermiso('buscar-modelos');
    expect(() => new destino.XMLHttpRequest().open('POST', HF)).toThrow();
    expect(abrir).not.toHaveBeenCalled();
    new destino.XMLHttpRequest().open('GET', HF, true);
    expect(abrir).toHaveBeenCalledWith('GET', HF, true);
  });

  it('nunca abre un WebSocket', () => {
    const {puerta, destino, WebSocketReal} = montar();
    puerta.abrirPermiso('buscar-modelos');
    expect(() => new destino.WebSocket('wss://huggingface.co')).toThrow();
    expect(WebSocketReal).not.toHaveBeenCalled();
  });
});
