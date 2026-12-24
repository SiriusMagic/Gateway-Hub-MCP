import * as RNFS from '@dr.pogodin/react-native-fs';

import {comprobarSalida} from './puerta';

/** `RNFS.downloadFile` por la puerta de red. Es el único sitio que lo llama. */
export const downloadFile: typeof RNFS.downloadFile = options => {
  comprobarSalida(options.fromUrl);
  return RNFS.downloadFile(options);
};
