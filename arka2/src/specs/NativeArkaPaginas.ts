import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/** Lo que enseñan las páginas de Arka. Las listas llegan como JSON (`src/arka/paginas.ts`). */
export interface Spec extends TurboModule {
  apps(): Promise<string>;
  conectar(paquete: string, si: boolean): Promise<string>;
  conectarTodas(si: boolean): Promise<string>;
  abrir(paquete: string, conexion: boolean): Promise<boolean>;
  memoria(): Promise<string>;
  encenderMemoria(si: boolean): Promise<string>;
  guardarRecuerdo(id: string, texto: string): Promise<string>;
  olvidarRecuerdo(id: string): Promise<string>;
  memoriaParaElModelo(): Promise<string>;
  frases(): Promise<string>;
  ordenes(): Promise<string>;
  ensenar(texto: string, intento: string): Promise<string>;
  noEsOrden(texto: string): Promise<string>;
  tareas(): Promise<string>;
  guardarTarea(json: string): Promise<string>;
  encenderTarea(id: string, si: boolean): Promise<string>;
  borrarTarea(id: string): Promise<string>;
  seguridad(): Promise<string>;
  borrarCierres(): Promise<boolean>;
  puertos(completo: boolean): Promise<string>;
  dejarDeMirar(): void;
  olvidarFrase(intento: string, texto: string): Promise<string>;
}

export default TurboModuleRegistry.get<Spec>('ArkaPaginas');
