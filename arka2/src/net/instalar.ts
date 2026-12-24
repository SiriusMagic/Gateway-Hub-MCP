import {instalarPuerta} from './puerta';

// Se importa el primero en `index.js`: nada debe guardar antes una referencia
// a los globales de red sin puerta.
instalarPuerta();
