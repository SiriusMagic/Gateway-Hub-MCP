import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/** Una respuesta de Arka a una orden. */
export type RespuestaArka = {
  id: string;
  texto: string;
  /** La app que la hizo («Reloj»); vacío si fue Arka. */
  app: string;
  /** hecho | espera | pregunta | permiso | fallo */
  estado: string;
  /** El permiso de Android que falta, o vacío. */
  pide: string;
  /** La página de la app que hay que abrir: prueba | modelos, o vacío. */
  pagina: string;
  /** El id de la respuesta anterior que corrige, o vacío. */
  reemplaza: string;
};

export interface Spec extends TurboModule {
  /** Si el texto de la persona es una orden. Nunca se le pasa lo que escribe el modelo. */
  entiende(texto: string, chat: string): Promise<boolean>;
  atender(
    texto: string,
    porVoz: boolean,
    chat: string,
  ): Promise<Array<RespuestaArka>>;
  /** La persona contestó al permiso que pidió la última respuesta. */
  reanudar(concedido: boolean, chat: string): Promise<Array<RespuestaArka>>;
  /** Olvida preguntas y listas a medias. */
  olvidar(): void;
  mcpLocal(): Promise<boolean>;
  ponerMcpLocal(encendido: boolean): void;
  /** El idioma elegido en Arka («es» | «en»): el de lo que contesta. */
  idioma(codigo: string): void;
  /** Una respuesta anterior resultó no ser verdad: la música no empezó a sonar. */
  readonly onCorreccion: CodegenTypes.EventEmitter<RespuestaArka>;
}

export default TurboModuleRegistry.get<Spec>('ArkaBrain');
