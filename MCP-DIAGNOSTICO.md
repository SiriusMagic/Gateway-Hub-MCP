# Comprobar la conexión con una app de la familia

Para Arka 2.0. No usa internet y nada de esto sale del teléfono.

1. En la app de destino, abre sus Ajustes y enciende su conexión con Arka. Las más nuevas (SMS 1.0.2) solo se encienden ahí,
   por unos días.
2. En **Arka › Ajustes › Arka**, enciende **Permitir MCP local**.
3. Abre **Apps conectadas** en esa misma pantalla y toca **Actualizar**. Cada app dice si está disponible, apagada (y por
   qué), sin actualizar o con otra firma. Android comprueba que las dos estén firmadas con la misma clave.
4. Toca **Qué pedirle**, copia una frase y pégala en el chat.

En **Arka › Ajustes › Arka › Seguridad** están los accesos que anotó cada app y los rechazados.

## Qué recibe la app

La orden escrita y la dictada siguen el mismo camino. «Pon New Americana al 50 %» es una sola llamada firmada a Stone; el
volumen viaja como número y Stone lo aplica antes de reproducir:

```json
{
  "jsonrpc": "2.0",
  "id": "7ff7419e-069c-4450-be51-305779a066f4",
  "method": "tools/call",
  "params": {
    "name": "player_play_by_title",
    "arguments": { "titulo": "New Americana", "volumen": 50 }
  }
}
```

Si Stone no confirma el inicio, Arka dice que el resultado está sin confirmar y no repite la llamada: pudo haber empezado.

## Si algo falla

| Lo que dice Arka | Qué hacer |
| --- | --- |
| Actualízala: esta versión no sabe firmar | Instala la última versión de esa app |
| Tiene otra firma | No es de la familia: Arka no le habla |
| Su conexión con Arka está apagada | Enciéndela en los ajustes de esa app |
| No respondió | Ábrela y vuelve a intentarlo |
