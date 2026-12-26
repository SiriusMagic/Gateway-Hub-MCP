# Experimento: un modelo repartido entre dos teléfonos

No está en ninguna app. Medido el 26-12-2026 en un ordenador, **no en teléfonos**: dos procesos con dos núcleos cada uno (Xeon
2,1 GHz) y un intermediario que retrasa y frena la red. llama.cpp `e922afc6e` con su RPC experimental (`GGML_RPC`), modelos
Qwen3.5 Q4_K_M. La mitad de las capas va en cada proceso y la capa de salida se queda en el principal.

Palabras (tokens) por segundo al escribir:

| Red (retraso de ida, velocidad) | 2B   | 9B   |
| ------------------------------- | ---- | ---- |
| Un solo aparato                 | 7,18 | 1,89 |
| Dos, sin freno                  | 7,07 | 1,82 |
| Dos, 1,5 ms y 250 Mbit/s        | 6,57 | 1,85 |
| Dos, 5 ms y 60 Mbit/s           | 5,96 | 1,72 |
| Dos, 20 ms y 15 Mbit/s          | 4,54 | 1,62 |
| Dos, 50 ms y 5 Mbit/s           | 2,98 | —    |

El 9B se midió una vez, con 12 tokens; el 2B, dos o tres veces, con 32.

- **No acelera:** los aparatos trabajan por turnos. Sirve para que quepa un modelo mayor.
- **La capa de salida, en el principal** (`-ot "token_embd=CPU;^output=CPU"`). Si no, vuelve 1 MB por token: el 2B a 60 Mbit/s cae
  a 3,44. Con ella viajan unos 140 kB de ida y 8 kB de vuelta.
- **Memoria del 9B:** 2,2 GB en el segundo proceso; al principal le quedan unos 3,5 GB de pesos, más el contexto.
- **Respuesta:** de tres preguntas sin azar, dos salieron idénticas y una con otras palabras (mismo resultado, 391). Quitar la
  optimización `repack` también cambia el texto en un solo aparato; la parte remota no la usa.

## Con un modelo de expertos (MoE)

LFM2.5-8B-A1B Q4_K_M (5,16 GB): 32 expertos por capa, 24 capas; en cada token y en cada capa se eligen 4. Mismo montaje, dos
repeticiones; no se comparó el texto de las respuestas.

| Red                      | Reparto por capas | Todos los expertos en el otro aparato |
| ------------------------ | ----------------- | ------------------------------------- |
| Un solo aparato          | 9,87              | —                                     |
| Dos, sin freno           | 9,03              | 6,53                                  |
| Dos, 1,5 ms y 250 Mbit/s | 8,73              | 3,97                                  |
| Dos, 5 ms y 60 Mbit/s    | 7,17              | 2,12                                  |
| Dos, 20 ms y 15 Mbit/s   | 4,91              | 0,75                                  |

Se reparte por capas: así se cruza la red una vez por token. Con los expertos fuera, se cruza en cada capa. En el segundo
proceso, por capas: 2,4 GB.

## Antes de llevarlo a la app

- Medir en teléfonos: la parte remota va sin `repack`, que en ARM puede pesar bastante más que aquí, y el calor.
- El RPC de llama.cpp no tiene clave ni cifrado, y sus autores piden no abrirlo a una red. Tendría que ir dentro del canal
  emparejado y cifrado de Arka Servidor, sin puerto propio, y tratar como peligroso lo que llegue.
- Los pesos del segundo teléfono: 2,2 GB por la red cada vez, o guardados allí.
- Si un teléfono se va a media respuesta, se pierde la respuesta: hay que decirlo y ofrecer un modelo que quepa en uno.
