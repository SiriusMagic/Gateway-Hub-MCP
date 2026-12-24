import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export interface Spec extends TurboModule {
  /** Avisa a la puerta nativa de si la persona ha pedido algo de internet. */
  setOpen(open: boolean): void;
}

export default TurboModuleRegistry.get<Spec>('ArkaNetGate');
