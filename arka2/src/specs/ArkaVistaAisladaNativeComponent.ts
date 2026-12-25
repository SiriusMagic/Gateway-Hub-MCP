import {codegenNativeComponent} from 'react-native';
import type {CodegenTypes, HostComponent, ViewProps} from 'react-native';

export interface NativeProps extends ViewProps {
  /** La página tal como la escribió el modelo; el aislamiento lo pone Android. */
  html: string;
  conJavaScript?: CodegenTypes.WithDefault<boolean, false>;
  /** Un error de la página: texto suyo, no de Arka. `linea` 0: no se sabe. */
  onFallo?: CodegenTypes.DirectEventHandler<
    Readonly<{que: string; linea: CodegenTypes.Int32}>
  >;
  /** SIN_JS | CAIDA */
  onAviso?: CodegenTypes.DirectEventHandler<Readonly<{que: string}>>;
}

export default codegenNativeComponent<NativeProps>('ArkaVistaAislada', {
  excludedPlatforms: ['iOS'],
}) as HostComponent<NativeProps>;
