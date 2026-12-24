/**
 * Guardia estática: falla si el código de producción abre un puerto, llama a
 * la red fuera de la puerta o nombra un servidor que nadie ha revisado.
 */
import fs from 'fs';
import path from 'path';

import en from '../../locales/en.json';
import es from '../../locales/es.json';

const RAIZ = path.join(__dirname, '../../..');

const listar = (carpeta: string, extension: RegExp): string[] =>
  fs
    .readdirSync(path.join(RAIZ, carpeta), {withFileTypes: true})
    .flatMap(entrada => {
      const ruta = `${carpeta}/${entrada.name}`;
      if (entrada.isDirectory()) {
        return entrada.name === '__tests__' ? [] : listar(ruta, extension);
      }
      return extension.test(entrada.name) ? [ruta] : [];
    });

const leer = (ruta: string) => fs.readFileSync(path.join(RAIZ, ruta), 'utf8');

const sinComentarios = (texto: string) =>
  texto.replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|\s)\/\/.*$/gm, '$1');

const js = ['App.tsx', 'index.js', ...listar('src', /\.(ts|tsx|js)$/)];
const nativo = listar('android/app/src/main', /\.(kt|java|cpp|h|xml)$/);

const conPatron = (rutas: string[], patron: RegExp) =>
  rutas.filter(ruta => patron.test(sinComentarios(leer(ruta))));

describe('puertos', () => {
  it('nada escucha en un puerto', () => {
    expect(js.length).toBeGreaterThan(300);
    expect(nativo.length).toBeGreaterThan(20);
    expect(
      conPatron(
        [...js, ...nativo],
        /ServerSocket|DatagramSocket|createServer|HttpServer|NanoHTTPD|\.listen\(|\bbind\s*\(\s*(sock|fd|InetSocketAddress)|tcp-socket/,
      ),
    ).toEqual([]);
  });

  it('no hay dependencias que sirvan o llamen por su cuenta', () => {
    const {dependencies, devDependencies} = JSON.parse(leer('package.json'));
    expect(
      Object.keys({...dependencies, ...devDependencies}).filter(nombre =>
        /tcp-socket|udp|http-server|axios|supabase|firebase|sentry|analytics|iap|google-signin|apple-authentication/.test(
          nombre,
        ),
      ),
    ).toEqual([]);
  });
});

describe('red', () => {
  it('solo estos sitios usan fetch, XMLHttpRequest o descargas', () => {
    expect(
      conPatron(
        js,
        /(?<![.\w])fetch\(|new XMLHttpRequest|new WebSocket|new EventSource|RNFS\.(downloadFile|uploadFiles)/,
      ).sort(),
    ).toEqual([
      // Servidores remotos: sin entrada en la interfaz y cerrados por la
      // puerta (su host no está en la lista) hasta la etapa C.
      'src/api/eventStream.ts',
      'src/api/http.ts',
      'src/api/llamaServer/props.ts',
      'src/api/servers/detect.ts',
      'src/net/descargas.ts',
      'src/net/http.ts',
      'src/net/puerta.ts',
    ]);
  });

  it('solo una acción de la persona abre la puerta', () => {
    expect(conPatron(js, /abrirPermiso\(|conPermiso\(/).sort()).toEqual([
      'src/components/VoiceSetupSheet/VoiceSetupSheet.tsx',
      'src/net/puerta.ts',
      'src/screens/ModelsScreen/HFModelSearch/HFModelSearch.tsx',
      'src/screens/ModelsScreen/ModelsScreen.tsx',
      'src/store/ASRStore.ts',
      'src/store/ModelStore.ts',
      'src/store/TTSStore.ts',
    ]);
  });

  it('la puerta se instala antes que la aplicación', () => {
    const indice = leer('index.js');
    expect(indice.indexOf('./src/net/instalar')).toBeGreaterThan(0);
    expect(indice.indexOf('./src/net/instalar')).toBeLessThan(
      indice.indexOf("'./App'"),
    );
  });

  it('no nombra servidores fuera de los revisados', () => {
    const hosts = new Set(
      js.flatMap(ruta =>
        [
          ...sinComentarios(leer(ruta)).matchAll(
            /\b(?:https?|wss?):\/\/([\w.-]+)/g,
          ),
        ].map(encontrado => encontrado[1]),
      ),
    );
    expect([...hosts].sort()).toEqual(HOSTS_REVISADOS);
  });
});

/** Los que no son de Hugging Face son enlaces que abre el navegador. */
const HOSTS_REVISADOS = ['github.com', 'huggingface.co'];

const claves = (valor: unknown, prefijo = ''): string[] =>
  typeof valor === 'object' && valor !== null
    ? Object.entries(valor).flatMap(([clave, hijo]) =>
        claves(hijo, `${prefijo}.${clave}`),
      )
    : [prefijo];

describe('textos', () => {
  it('el español está completo', () => {
    const propias = new Set(claves(es));
    expect(claves(en).filter(clave => !propias.has(clave))).toEqual([]);
  });

  it.each(
    fs.readdirSync(path.join(RAIZ, 'src/locales')).filter(n => /json$/.test(n)),
  )('%s no lleva la marca de PocketPal ni PalsHub', nombre => {
    const textos = JSON.parse(leer(`src/locales/${nombre}`));
    // Licencias es el único sitio que debe nombrar el proyecto de origen.
    delete textos.about?.licensesIntro;
    expect(JSON.stringify(textos)).not.toMatch(/pocket ?pal|palshub/i);
  });
});
