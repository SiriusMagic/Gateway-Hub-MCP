import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/** El otro teléfono de la persona, con Arka Servidor. */
export type EstadoDelServidor = {
  emparejado: boolean;
  nombre: string;
  modelo: string;
  contexto: number;
  /** Por la red de Wi-Fi Direct que crea el otro teléfono, sin router. */
  directo: boolean;
};

export type TextosDeEmparejar = {
  titulo: string;
  detalle: string;
  otro: string;
  aceptar: string;
  cancelar: string;
};

export type TrozoDelServidor = {
  id: string;
  /** Falso: todavía no escribe, solo dice que sigue ahí. */
  texto: boolean;
  /** JSON: `{c?, r?, h?}` o `{delante?, van?, total?}`. */
  dice: string;
};

/** El código que se lee y el token no pasan por aquí: los usa y los cierra Android. */
export interface Spec extends TurboModule {
  estado(): Promise<EstadoDelServidor>;
  /** Se conecta para saber si está. Falla con el motivo. */
  mirar(): Promise<EstadoDelServidor>;
  /** Con la cámara. Vacío si quedó emparejado; CANCEL si la persona lo dejó; si no, el motivo. */
  escanear(textos: TextosDeEmparejar): Promise<string>;
  pegar(textos: TextosDeEmparejar): Promise<string>;
  olvidar(): Promise<void>;
  /** La respuesta entera en JSON, o falla con el motivo. */
  generar(id: string, peticion: string): Promise<string>;
  cortar(): void;
  /** El chat deja de usarlo: suelta la red directa, si la hay. */
  soltar(): void;
  /** Falta tocar «Dejar entrar» en el otro teléfono. */
  readonly onEspera: CodegenTypes.EventEmitter<void>;
  readonly onTrozo: CodegenTypes.EventEmitter<TrozoDelServidor>;
}

export default TurboModuleRegistry.get<Spec>('ArkaServidor');
