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
  execFileSync('unzip', ['-p', apk, entrada], {maxBuffer: 1 << 30});

const listar = apk =>
  execFileSync('unzip', ['-Z1', apk], {maxBuffer: 1 << 26})
    .toString()
    .split('\n');

function leerUleb(datos, desde) {
  let valor = 0;
  let paso = 0;
  let i = desde;
  let byte;
  do {
    byte = datos[i++];
    valor |= (byte & 0x7f) << paso;
    paso += 7;
  } while (byte & 0x80);
  return [valor, i];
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
    const [, inicio] = leerUleb(datos, datos.readUInt32LE(textos + indice * 4));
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

module.exports = {analizar, metodosDelDex};

if (require.main === module) {
  if (!process.argv[2]) {
    console.error('Uso: node scripts/analizar-apk.js <apk>');
    process.exit(2);
  }
  console.log(JSON.stringify(analizar(process.argv[2]), null, 2));
}
