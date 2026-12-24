#!/usr/bin/env node
/**
 * Busca puertos y destinos de red en un APK ya compilado.
 *
 *   node scripts/analizar-apk.js <apk>
 *
 * Mira tres sitios: los métodos a los que llaman los dex, los símbolos que
 * importan las bibliotecas nativas y las direcciones del paquete de
 * JavaScript. Sale con error si aparece algo que no esté en las listas de
 * abajo, donde cada excepción lleva su motivo.
 */
const {execFileSync} = require('child_process');

const {readDynsym} = require('./verify-android-payload');

const leer = (apk, entrada) =>
  execFileSync('unzip', ['-p', apk, entrada], {maxBuffer: 2 ** 30});

const listar = apk =>
  execFileSync('unzip', ['-Z1', apk], {maxBuffer: 2 ** 26})
    .toString()
    .split('\n');

/** Salta la longitud (uleb128) que precede a cada texto. */
function trasLongitud(datos, desde) {
  let i = desde;
  while (datos[i] >= 0x80) {
    i++;
  }
  return i + 1;
}

/** Tabla de métodos de un dex: todo lo que define o llama. */
function metodosDelDex(datos) {
  if (datos.toString('latin1', 0, 4) !== 'dex\n') {
    throw new Error('No es un dex');
  }
  const textos = datos.readUInt32LE(0x3c);
  const tipos = datos.readUInt32LE(0x44);
  const cuantos = datos.readUInt32LE(0x58);
  const metodos = datos.readUInt32LE(0x5c);
  const texto = indice => {
    const inicio = trasLongitud(datos, datos.readUInt32LE(textos + indice * 4));
    return datos.toString('utf8', inicio, datos.indexOf(0, inicio));
  };
  return Array.from({length: cuantos}, (_, i) => {
    const base = metodos + i * 8;
    const clase = texto(
      datos.readUInt32LE(tipos + datos.readUInt16LE(base) * 4),
    );
    return `${clase}->${texto(datos.readUInt32LE(base + 4))}`;
  });
}

const PUERTOS_JAVA =
  /^Ljava(x)?\/.*(ServerSocket|DatagramSocket|MulticastSocket|DatagramChannel|HttpServer)\S*->|^Landroid\/net\/LocalServerSocket;->/;

/**
 * OkHttp nombra estos dos métodos en su código de cierre y de diagnóstico.
 * Sin constructor, `bind` ni `accept` en el APK no hay puerto que abrir.
 */
const PUERTOS_JAVA_REVISADOS = [
  'Ljava/net/DatagramSocket;->getLocalPort',
  'Ljava/net/ServerSocket;->close',
];

/** Direcciones que están en el paquete de JavaScript y por qué. */
const HOSTS_REVISADOS = {
  // El único destino que la puerta deja pasar.
  'huggingface.co': 'modelos y voces',
  // Ejemplo de dirección en una pantalla cerrada hasta la etapa C.
  '192.168.1.100': 'texto de ejemplo',
  // Mensajes de error de las bibliotecas; nadie las abre.
  'callstack.github.io': 'aviso de react-native-paper',
  'dev.to': 'aviso de react-native-vision-camera',
  'docs.expo.dev': 'aviso de una biblioteca',
  'docs.swmansion.com': 'aviso de reanimated y worklets',
  'fb.me': 'aviso de prop-types',
  'mrousavy.com': 'aviso de react-native-vision-camera',
  'npms.io': 'aviso de core-js',
  'react.dev': 'aviso de React',
  'reactnative.dev': 'aviso de React Native',
  'reactnavigation.org': 'aviso de React Navigation',
  // Textos de Licencias.
  'codeberg.org': 'licencias',
  'creativecommons.org': 'licencias',
  'dojofoundation.org': 'licencias',
  'dr.pogodin.studio': 'licencias',
  'github.com': 'licencias y avisos de bibliotecas',
  'js.foundation': 'licencias',
  'kossnocorp.mit-license.org': 'licencias',
  'mathiasbynens.be': 'licencias',
  'scripts.sil.org': 'licencias',
  'sindresorhus.com': 'licencias',
  'underscorejs.org': 'licencias',
  'www.apache.org': 'licencias',
};

const PUERTOS_NATIVOS = new Set(['bind', 'listen', 'accept', 'accept4']);

const direcciones = datos =>
  new Set(
    [
      ...datos
        .toString('latin1')
        .matchAll(/\b(?:https?|wss?):\/\/([A-Za-z0-9.-]*[A-Za-z0-9])/g),
    ].map(encontrado => encontrado[1].toLowerCase()),
  );

function analizar(apk) {
  const entradas = listar(apk);
  const puertosJava = new Set();
  const puertosNativos = {};
  for (const entrada of entradas) {
    if (/^classes\d*\.dex$/.test(entrada)) {
      metodosDelDex(leer(apk, entrada))
        .filter(metodo => PUERTOS_JAVA.test(metodo))
        .forEach(metodo => puertosJava.add(metodo));
    } else if (/\.so$/.test(entrada) && entrada.startsWith('lib/')) {
      const usados = readDynsym(leer(apk, entrada))
        .filter(({name, defined}) => !defined && PUERTOS_NATIVOS.has(name))
        .map(({name}) => name);
      if (usados.length > 0) {
        puertosNativos[entrada] = usados.sort();
      }
    }
  }
  return {
    puertosJava: [...puertosJava].sort(),
    puertosNativos,
    hosts: [...direcciones(leer(apk, 'assets/index.android.bundle'))].sort(),
  };
}

/** Lo que el APK trae y nadie ha revisado. Vacío si todo está en orden. */
function sinRevisar({puertosJava, puertosNativos, hosts}) {
  return [
    ...puertosJava.filter(m => !PUERTOS_JAVA_REVISADOS.includes(m)),
    ...Object.entries(puertosNativos).map(
      ([lib, usados]) => `${lib}: ${usados.join(', ')}`,
    ),
    ...hosts.filter(host => !Object.hasOwn(HOSTS_REVISADOS, host)),
  ];
}

module.exports = {analizar, metodosDelDex, sinRevisar};

if (require.main === module) {
  if (!process.argv[2]) {
    console.error('Uso: node scripts/analizar-apk.js <apk>');
    process.exit(2);
  }
  const encontrado = analizar(process.argv[2]);
  console.log(JSON.stringify(encontrado, null, 2));
  const nuevo = sinRevisar(encontrado);
  if (nuevo.length > 0) {
    console.error(`Sin revisar:\n  ${nuevo.join('\n  ')}`);
    process.exit(1);
  }
}
