import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export type EstadoDeLaSalida = {
  encendida: boolean;
  configurada: boolean;
  direccion: string;
  modelo: string;
  /** El único servidor al que irá la clave. */
  servidor: string;
  tieneClave: boolean;
  /** Al actualizar se borraron claves antiguas y la persona aún no lo ha leído. */
  avisoDeBorrado: boolean;
};

export type TextosDeLaClave = {
  titulo: string;
  detalle: string;
  guardar: string;
  cancelar: string;
};

/** La clave nunca pasa por aquí: Android la pide, la cifra y la usa. */
export interface Spec extends TurboModule {
  estado(): Promise<EstadoDeLaSalida>;
  /** Vacío si se guardó; si no, ADDRESS | MODEL | KEYSTORE. */
  guardar(direccion: string, modelo: string): Promise<string>;
  /** Vacío si se guardó; CANCEL si la persona lo dejó; si no, el motivo. */
  pedirClave(textos: TextosDeLaClave): Promise<string>;
  olvidarClave(): Promise<void>;
  encender(si: boolean): Promise<boolean>;
  /** Vacío si contestó bien; si no, el motivo. */
  probar(): Promise<string>;
  /** `[{role, content}]` en JSON; devuelve texto o falla con el motivo. */
  preguntar(mensajes: string): Promise<string>;
  cortar(): void;
  borrarCredenciales(): Promise<boolean>;
  avisoVisto(): void;
}

export default TurboModuleRegistry.get<Spec>('ArkaSalida');
