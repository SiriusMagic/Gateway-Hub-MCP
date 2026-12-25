import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/**
 * «Revisar una app»: solo mira, y nada sale del teléfono. Todo sale como JSON (formas en
 * `src/arka/revisar.ts`). Si algo no se puede, se rechaza con el motivo como `code`.
 */
export interface Spec extends TurboModule {
  /** Las instaladas que Android deja ver. */
  apps(): Promise<string>;
  /** Lo dicho, o el nombre de una app → su paquete, o ''. */
  busca(dicho: string): Promise<string>;
  /** Quién manda en el teléfono ahora mismo. */
  activas(): Promise<string>;
  archivo(uri: string): Promise<string>;
  instalada(paquete: string): Promise<string>;
  parar(): void;
  /** `cual`: archivos, clases o direcciones. */
  lista(
    id: number,
    cual: string,
    texto: string,
    desde: number,
  ): Promise<string>;
  /** El informe, para copiar o compartir. */
  texto(id: number): Promise<string>;
  /** Lo que ve el modelo: nada escrito por quien hizo la app. */
  paraElModelo(id: number): Promise<string>;
  olvida(): Promise<boolean>;
}

export default TurboModuleRegistry.get<Spec>('ArkaRevisar');
