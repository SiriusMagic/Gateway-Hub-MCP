/**
 * El transformador de siempre (SVG incluido) con un caso aparte.
 *
 * `phonemize/dist/en-g2p.cjs` guarda su diccionario de pronunciación inglesa en
 * 100 844 constantes sueltas y dos objetos que las juntan. Analizarlo le cuesta
 * a Metro más de 3 GB de memoria. Aquí el mismo diccionario pasa a ser un solo
 * texto JSON: mismas claves, mismos valores y mismo orden. El segundo objeto
 * repite el primero y la biblioteca solo lee su `default`, así que se queda en eso.
 */
const svg = require('react-native-svg-transformer/react-native');

const DICCIONARIO = /[/\\]phonemize[/\\]dist[/\\]en-g2p\.[cm]js$/;

const FINAL = '});';

function compactar(codigo) {
  const objeto = codigo.indexOf(';var dict={');
  const inicio = codigo.lastIndexOf(';const ', objeto) + 1;
  const repetido = codigo.indexOf('},dictionary$1=Object.freeze({', objeto);
  const fin = codigo.indexOf(FINAL, repetido) + FINAL.length;
  if (objeto < 0 || inicio === 0 || repetido < 0 || fin < repetido) {
    throw new Error('phonemize ha cambiado: revisa scripts/metro-transformer');
  }
  // eslint-disable-next-line no-new-func
  const [dict, espacio] = new Function(
    `${codigo.slice(inicio, fin)}return [dict, dictionary$1]`,
  )();
  const {default: porDefecto, ...nombres} = espacio;
  if (
    porDefecto !== dict ||
    Object.keys(nombres).some(nombre => nombres[nombre] !== dict[nombre])
  ) {
    throw new Error('phonemize ha cambiado: revisa scripts/metro-transformer');
  }
  const texto = JSON.stringify(JSON.stringify(dict));
  return (
    codigo.slice(0, inicio) +
    `var dict=JSON.parse(${texto}),` +
    'dictionary$1=Object.freeze({__proto__:null,default:dict});' +
    codigo.slice(fin)
  );
}

module.exports = {
  ...svg,
  compactar,
  transform: datos =>
    svg.transform(
      DICCIONARIO.test(datos.filename)
        ? {...datos, src: compactar(datos.src)}
        : datos,
    ),
};
