const fs = require('fs');
const path = require('path');
const vm = require('vm');

const {parse} = require('@babel/parser');
const traverse = require('@babel/traverse').default;

const {compactar} = require('../metro-transformer');

const DIST = path.join(__dirname, '../../node_modules/phonemize/dist');
const original = fs.readFileSync(path.join(DIST, 'en-g2p.cjs'), 'utf8');

const ejecutar = codigo => {
  const exportado = {};
  vm.runInThisContext(`(function(exports,require){${codigo}\n})`)(
    exportado,
    nombre => require(path.join(DIST, nombre)),
  );
  return new exportado.G2PModel();
};

describe('diccionario inglés de phonemize', () => {
  const compacto = compactar(original);

  it('conserva claves, valores y orden', () => {
    const antes = Object.entries(ejecutar(original).dictionary);
    expect(antes.length).toBeGreaterThan(100000);
    expect(
      JSON.stringify(Object.entries(ejecutar(compacto).dictionary)) ===
        JSON.stringify(antes),
    ).toBe(true);
  });

  it('pronuncia igual', () => {
    const [antes, ahora] = [ejecutar(original), ejecutar(compacto)];
    for (const palabra of ['hello', 'record', 'zyxtoria']) {
      expect(ahora.predict(palabra)).toBe(antes.predict(palabra));
    }
  });

  it('no deja fuera ninguna constante que use el resto del código', () => {
    const libres = [];
    traverse(parse(compacto), {
      Program: ruta => {
        libres.push(...Object.keys(ruta.scope.globals));
      },
    });
    expect(libres.filter(nombre => !(nombre in globalThis)).sort()).toEqual([
      'exports',
      'require',
    ]);
  });

  it('avisa si la biblioteca cambia de forma', () => {
    expect(() => compactar('var otro={};')).toThrow('phonemize ha cambiado');
  });
});
