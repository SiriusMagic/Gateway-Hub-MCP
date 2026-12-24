import type {MessageType} from './types';

/**
 * Si el modelo ve las órdenes que resolvió Arka y sus respuestas. Apagado: el
 * modelo no sabe qué se le pidió al teléfono. Para cambiarlo basta esta línea.
 */
export const MODELO_VE_ORDENES = false;

export type EstadoDeOrden =
  | 'hecho'
  | 'espera'
  | 'pregunta'
  | 'permiso'
  | 'fallo';

/** Lo que guarda la respuesta de Arka en `metadata.arka`. */
export interface DatosDeArka {
  /** Id de la respuesta en Arka; en la fila de la persona no está. */
  id?: string;
  /** La app que lo hizo, o vacío si fue Arka. */
  app?: string;
  estado?: EstadoDeOrden;
}

export const datosDeArka = (
  message: Pick<MessageType.Any, 'metadata'>,
): DatosDeArka | undefined => message.metadata?.arka;

/** Una orden de la persona a Arka o la respuesta de Arka: no es del modelo. */
export const esFilaDeArka = (
  message: Pick<MessageType.Any, 'metadata'>,
): boolean => !!message.metadata?.arka;
