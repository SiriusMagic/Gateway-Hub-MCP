import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/** Lo que dejó Arka 1.1.2 en el teléfono. Las listas llegan como JSON (`src/arka/migracion.ts`). */
export interface Spec extends TurboModule {
  chats(desde: number): Promise<string>;
  chatsHechos(copiados: number, danados: number): Promise<boolean>;
  /** Borra `chats.json`; falso si la copia no ha terminado o no se pudo. */
  borrarChats(): Promise<boolean>;
  estado(): Promise<string>;
  mover(id: string, versionDeVoz: number): Promise<string>;
  registrado(id: string): Promise<boolean>;
  devolver(id: string): Promise<boolean>;
  reintentar(id: string): Promise<boolean>;
  borrar(id: string): Promise<string>;
  avisoVisto(): Promise<boolean>;
}

export default TurboModuleRegistry.get<Spec>('ArkaMigracion');
