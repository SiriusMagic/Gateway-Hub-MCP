const MAX = 40;

/** Un nombre de proyecto a partir de lo que se pide: «hazme una página que calcule pintura» → «Calcule pintura». */
export const nombreDe = (pide: string): string => {
  const limpio = pide
    .trim()
    .split(/[\n:;]|\.(?=\s|$)/)[0]
    .replace(
      /^(?:por favor,? )?(?:haz|hazme|crea|cr[eé]ame|crear|programa|dise[ñn]a|make|create|build)(?: me)? (?:una?|otra|an?) (?:p[aá]gina|app|aplicaci[oó]n|sitio|web page|web|page|site)(?: web| html)?(?: en \S+\.html?)?(?: (?:que|con|para|de|with|that|for))?\s*/i,
      '',
    )
    .trim();
  const texto = limpio || pide.trim();
  const corto =
    texto.length <= MAX
      ? texto
      : texto
          .slice(0, MAX + 1)
          .replace(/\s+\S*$/, '')
          .slice(0, MAX);
  return corto.charAt(0).toUpperCase() + corto.slice(1);
};
