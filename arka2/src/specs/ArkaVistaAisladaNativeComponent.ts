import {codegenNativeComponent} from 'react-native';
import type {CodegenTypes, HostComponent, ViewProps} from 'react-native';

export interface NativeProps extends ViewProps {
  /** La página tal como la escribió el modelo; el aislamiento lo pone Android. */
  html: string;
  conJavaScript?: CodegenTypes.WithDefault<boolean, false>;
  /** SIN_JS | CAIDA */
  onAviso?: CodegenTypes.DirectEventHandler<Readonly<{que: string}>>;
}

export default codegenNativeComponent<NativeProps>('ArkaVistaAislada', {
  excludedPlatforms: ['iOS'],
}) as HostComponent<NativeProps>;
