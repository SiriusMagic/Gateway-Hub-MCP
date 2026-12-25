import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/** Lo que enseñan las páginas de Arka. Las listas llegan como JSON (`src/arka/paginas.ts`). */
export interface Spec extends TurboModule {
  apps(): Promise<string>;
  conectar(paquete: string, si: boolean): Promise<string>;
  conectarTodas(si: boolean): Promise<string>;
  abrir(paquete: string, conexion: boolean): Promise<boolean>;
}

export default TurboModuleRegistry.get<Spec>('ArkaPaginas');
