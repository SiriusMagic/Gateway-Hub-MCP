import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/**
 * Los proyectos de «Código», en el espacio privado de Arka. Todo sale como JSON
 * (formas en `src/arka/codigo/proyectos.ts`). Si algo no se puede, se rechaza con
 * el motivo como `code` y el archivo como mensaje.
 */
export interface Spec extends TurboModule {
  lista(): Promise<string>;
  crear(nombre: string): Promise<string>;
  renombrar(id: string, nombre: string): Promise<string>;
  borrar(id: string): Promise<boolean>;
  estado(id: string): Promise<string>;
  charla(id: string): Promise<string>;
  ponerCharla(id: string, json: string): Promise<boolean>;
  leer(id: string, nombre: string): Promise<string>;
  /** Lo que pide el modelo. Borrar no está: solo lo hace la persona. */
  usar(id: string, cual: string, datos: string): Promise<string>;
  quitar(id: string, nombre: string): Promise<string>;
  punto(id: string, pide: string): Promise<boolean>;
  deshacer(id: string): Promise<string>;
  guardar(id: string): Promise<string>;
  descartar(id: string): Promise<string>;
  /** Lo que cambió de verdad desde el último punto. */
  cambiados(id: string): Promise<string>;
  diferencias(id: string): Promise<string>;
  pagina(id: string, entrada: string): Promise<string>;
  /** La ruta de un ZIP temporal. */
  exportar(id: string): Promise<string>;
  importar(uri: string, carpeta: boolean, nombre: string): Promise<string>;
}

export default TurboModuleRegistry.get<Spec>('ArkaCodigo');
