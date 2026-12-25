// Corre antes que la página, en todos los marcos. Quita lo que sale a la red sin pasar por la CSP: WebRTC y las pistas
// de <link> (dns-prefetch, preconnect). Un marco nuevo tendría estas piezas sin tocar: por eso tampoco se pueden crear.
(() => {
  if (window.__arka) return;
  Object.defineProperty(window, '__arka', {value: true});
  for (const k of Object.getOwnPropertyNames(window)) {
    if (/^(webkit|moz)?RTC|^WebTransport|^XSLTProcessor$/.test(k)) delete window[k];
  }
  const NO = /<((?:[^\s\/>:]+:)?)(link|base|iframe|frame|frameset|object|embed|portal|fencedframe)(?=[\s\/>]|$)/gi;
  const NOMBRE = /^(?:[^:]+:)?(link|base|iframe|frame|frameset|object|embed|portal|fencedframe)$/i;
  const limpia = s => String(s).replace(NO, '<$1x-$2');
  // Las reglas de «speculationrules» son JSON; como programa, un objeto JSON no hace nada.
  const programa = s => {
    try {
      const o = JSON.parse(s);
      return o && typeof o === 'object' && !Array.isArray(o) ? '0' : s;
    } catch {
      return s;
    }
  };
  window.trustedTypes?.createPolicy('default', {createHTML: limpia, createScript: programa, createScriptURL: s => s});

  const D = Document.prototype;
  const nombre = n => (NOMBRE.test(n) ? 'x-' + String(n).replace(/^.*:/, '') : n);
  const crea = D.createElement;
  const creaNS = D.createElementNS;
  D.createElement = function (n, o) { n = String(n); return crea.call(this, nombre(n), o); };
  D.createElementNS = function (ns, n, o) { n = String(n); return creaNS.call(this, ns, nombre(n), o); };
  // Una etiqueta partida entre dos write: el trozo espera al siguiente.
  for (const w of ['write', 'writeln']) {
    const escribe = D[w];
    let resto = '';
    D[w] = function (...a) {
      const s = resto + a.join('');
      const corte = /<[^\s>]*$/.exec(s);
      resto = corte ? corte[0] : '';
      return escribe.call(this, corte ? s.slice(0, corte.index) : s);
    };
  }
  // «class X extends HTMLLinkElement»: sin la tercera opción, no se puede construir.
  const C = window.CustomElementRegistry?.prototype;
  if (C) {
    const define = C.define;
    C.define = function (n, c) { return define.call(this, n, c); };
  }
  // Otras puertas de HTML que no pasan por Trusted Types.
  const VALE = ['innerHTML', 'outerHTML', 'insertAdjacentHTML', 'getHTML', 'setHTMLUnsafe', 'parseHTMLUnsafe'];
  for (const o of [Element.prototype, window.ShadowRoot?.prototype, Document, D]) {
    for (const k of o ? Object.getOwnPropertyNames(o) : []) if (/HTML/.test(k) && !VALE.includes(k)) delete o[k];
  }

  // Sin origen, localStorage lanza un error y para la página entera. Aquí es de mentira: dura lo que se ve la página.
  for (const cual of ['localStorage', 'sessionStorage']) {
    try { window[cual]; continue; } catch {}
    const m = new Map();
    const usos = {
      getItem: k => m.get(String(k)) ?? null,
      setItem: (k, v) => { m.set(String(k), String(v)); },
      removeItem: k => { m.delete(String(k)); },
      clear: () => m.clear(),
      key: i => [...m.keys()][i] ?? null,
    };
    const guarda = new Proxy(usos, {
      get: (o, k) => (k === 'length' ? m.size : k in o ? o[k] : m.get(k)),
      set: (o, k, v) => { m.set(String(k), String(v)); return true; },
      has: (o, k) => k in o || m.has(k),
      deleteProperty: (o, k) => { m.delete(k); return true; },
      ownKeys: () => [...m.keys()],
      getOwnPropertyDescriptor: (o, k) => (m.has(k) ? {value: m.get(k), writable: true, enumerable: true, configurable: true} : undefined),
    });
    Object.defineProperty(window, cual, {value: guarda});
  }
})();
