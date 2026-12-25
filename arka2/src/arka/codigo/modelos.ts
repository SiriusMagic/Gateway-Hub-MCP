/** Los modelos que se proponen para «Código». Vale cualquiera del teléfono. */
import {modelStore} from '../../store';
import {
  check,
  proposeChat,
  readTotalMemory,
  residentNow,
  withAdded,
} from '../../services/memory';
import {isDraftOnlyModel} from '../../utils/mtp';
import {
  ModelType,
  type HuggingFaceModel,
  type Model,
  type ModelFile,
} from '../../utils/types';

import {CONTEXTO_MINIMO} from './agente';

type Propuesto = {
  nombre: string;
  repo: string;
  /** La revisión probada: lo que se baja no cambia aunque cambie el repositorio. */
  revision: string;
  fichero: string;
  bytes: number;
  sha256: string;
  parametros: number;
};

export const PROPUESTOS: {normal: Propuesto; grande: Propuesto} = {
  normal: {
    nombre: 'Qwen3.5 2B',
    repo: 'unsloth/Qwen3.5-2B-GGUF',
    revision: 'f6d5376be1edb4d416d56da11e5397a961aca8ae',
    fichero: 'Qwen3.5-2B-Q4_K_M.gguf',
    bytes: 1280835840,
    sha256: 'aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223',
    parametros: 1881825088,
  },
  grande: {
    nombre: 'Qwen3.5 4B',
    repo: 'unsloth/Qwen3.5-4B-GGUF',
    revision: 'e87f176479d0855a907a41277aca2f8ee7a09523',
    fichero: 'Qwen3.5-4B-Q4_K_M.gguf',
    bytes: 2740937888,
    sha256: '00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4',
    parametros: 4205751296,
  },
};
export type Tamano = keyof typeof PROPUESTOS;

/** El mismo modelo, venga del repositorio que venga: que nadie lo baje dos veces. */
export const elPropuesto = (cual: Tamano): Model | undefined => {
  const {fichero, repo} = PROPUESTOS[cual];
  const mismos = modelStore.models.filter(m => m.filename === fichero);
  return (
    mismos.find(m => m.isDownloaded) ??
    mismos.find(m => modelStore.isDownloading(m.id)) ??
    mismos.find(m => m.id === `${repo}/${fichero}`)
  );
};

export const bajar = async (cual: Tamano): Promise<void> => {
  const p = PROPUESTOS[cual];
  const hf = {
    id: p.repo,
    author: p.repo.split('/')[0],
    url: `https://huggingface.co/${p.repo}`,
    specs: {gguf: {total: p.parametros}},
    siblings: [] as ModelFile[],
  } as HuggingFaceModel;
  const modelo = await modelStore.addHFModel(hf, {
    rfilename: p.fichero,
    url: `https://huggingface.co/${p.repo}/resolve/${p.revision}/${p.fichero}`,
    size: p.bytes,
    lfs: {oid: p.sha256, size: p.bytes, pointerSize: 0},
  } as ModelFile);
  if (modelo) {
    await modelStore.checkSpaceAndDownload(modelo.id);
  }
};

/** Los que ya están en el teléfono y sirven para escribir. */
export const losDelTelefono = (): Model[] =>
  modelStore.models.filter(
    m =>
      m.isDownloaded &&
      m.modelType !== ModelType.PROJECTION &&
      !isDraftOnlyModel(m),
  );

/**
 * Carga [modelo] con sitio para leer y escribir un archivo. El tamaño de contexto
 * es el mismo ajuste del chat, y no se baja si la persona tenía más. Si así no
 * cabe, vuelve a como estaba. Falso: no se pudo.
 */
export const cargar = async (modelo: Model): Promise<boolean> => {
  const antes = modelStore.contextInitParams.n_ctx;
  const cabe = Math.max(antes, CONTEXTO_MINIMO);
  const cargado = modelStore.activeModelId === modelo.id && !!modelStore.engine;
  if (cargado && modelStore.activeContextSettings?.n_ctx === cabe) {
    return true;
  }
  const memoria = check(
    withAdded(residentNow(), {chat: proposeChat(modelo, {nCtx: cabe})}),
    'context',
    await readTotalMemory(),
  );
  if (memoria.kind === 'checked' && memoria.status === 'wont_fit') {
    return false;
  }
  try {
    modelStore.setNContext(cabe);
    if (cargado) {
      await modelStore.releaseContext();
    }
    await modelStore.initContext(modelo);
    return true;
  } catch {
    modelStore.setNContext(antes);
    if (cargado) {
      await modelStore.initContext(modelo).catch(() => {});
    }
    return false;
  }
};
