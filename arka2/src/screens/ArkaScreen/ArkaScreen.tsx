import React, {useContext, useEffect} from 'react';
import {BackHandler, ScrollView} from 'react-native';

import {
  useIsFocused,
  useNavigation,
  useRoute,
  type NavigationProp,
  type ParamListBase,
} from '@react-navigation/native';
import {IconButton} from 'react-native-paper';

import {L10nContext} from '../../utils';
import {ROUTES} from '../../utils/navigationConstants';
import type {Translations} from '../../locales/types';

import {useEstilos} from './piezas';
import {AntesPage} from './AntesPage';
import {AppsPage} from './AppsPage';
import {AsistentePage} from './AsistentePage';
import {FrasesPage} from './FrasesPage';
import {MemoriaPage} from './MemoriaPage';
import {SalidaPage} from './SalidaPage';
import {SeguridadPage} from './SeguridadPage';
import {ServidorPage} from './ServidorPage';
import {TareasPage} from './TareasPage';

/** Las páginas que se abren desde Ajustes › Arka. */
export const PAGINAS = {
  antes: {
    Pagina: AntesPage,
    titulo: (l: Translations) => l.arka.before.title,
  },
  apps: {Pagina: AppsPage, titulo: (l: Translations) => l.arka.apps.title},
  asistente: {
    Pagina: AsistentePage,
    titulo: (l: Translations) => l.arka.assistant.title,
  },
  frases: {
    Pagina: FrasesPage,
    titulo: (l: Translations) => l.arka.phrases.title,
  },
  memoria: {
    Pagina: MemoriaPage,
    titulo: (l: Translations) => l.arka.memory.title,
  },
  salida: {Pagina: SalidaPage, titulo: (l: Translations) => l.arka.exit.title},
  seguridad: {
    Pagina: SeguridadPage,
    titulo: (l: Translations) => l.arka.security.title,
  },
  servidor: {
    Pagina: ServidorPage,
    titulo: (l: Translations) => l.arka.server.title,
  },
  tareas: {Pagina: TareasPage, titulo: (l: Translations) => l.arka.tasks.title},
};

export type PaginaDeAjustes = keyof typeof PAGINAS;

const cabecera = (texto: string, alTocar: () => void) => () => (
  <IconButton
    icon="arrow-left"
    accessibilityLabel={texto}
    testID="arka-volver"
    onPress={alTocar}
  />
);

export const ArkaScreen: React.FC = () => {
  const l10n = useContext(L10nContext);
  const estilos = useEstilos();
  const navigation = useNavigation<NavigationProp<ParamListBase>>();
  const enfocada = useIsFocused();
  const pagina =
    (useRoute().params as {pagina?: PaginaDeAjustes} | undefined)?.pagina ??
    'salida';
  const {Pagina, titulo} = PAGINAS[pagina];

  useEffect(() => {
    const volver = () => navigation.navigate(ROUTES.SETTINGS);
    navigation.setOptions({
      title: titulo(l10n),
      headerLeft: cabecera(l10n.screenTitles.settings, volver),
    });
    if (!enfocada) {
      return;
    }
    const atras = BackHandler.addEventListener('hardwareBackPress', () => {
      volver();
      return true;
    });
    return () => atras.remove();
  }, [navigation, titulo, l10n, enfocada]);

  // Al salir se desmonta: la próxima vez se lee de nuevo lo guardado.
  return enfocada ? (
    <ScrollView
      style={estilos.pantalla}
      contentContainerStyle={estilos.lista}
      keyboardShouldPersistTaps="handled">
      <Pagina key={pagina} />
    </ScrollView>
  ) : null;
};
