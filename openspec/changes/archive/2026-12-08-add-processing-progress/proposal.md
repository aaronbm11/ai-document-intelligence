# Propuesta: add-processing-progress

## Why

Procesar un PDF nuevo tarda unos 20 segundos y `POST /api/documents` no dice nada hasta el final. El frontend, que es el
cambio siguiente, necesita una pantalla de carga que muestre lo que ocurre de verdad. El usuario ha decidido que sean
pasos reales y no una animación inventada, así que el backend tiene que avisar al empezar cada uno.

## What Changes

- **Flujo de eventos opcional.** La misma subida, con `Accept: text/event-stream`, responde con eventos SSE que llegan a
  medida que ocurren. El navegador los lee con `fetch`.
- **Un evento `step` al empezar cada paso real:** leer el PDF, OCR de cada página que lo necesita, clasificar, extraer y
  validar.
  - Los pasos del LLM llevan el proveedor y el modelo configurado.
  - La extracción lleva además el tipo de documento detectado.
  - Un paso que no ocurre no aparece: un duplicado no tiene ninguno y un PDF en blanco no llega al LLM.
- **Un único evento final:** `document`, con el mismo documento que hoy y si es nuevo o duplicado, o `error`, con el mismo
  Problem Details que hoy.
- **Si el cliente se desconecta, el procesado termina y se guarda.** La llamada al LLM ya está pagada; al volver a subir
  el PDF se recibe el documento guardado.
- **Sin `Accept: text/event-stream`, nada cambia:** mismos códigos, `Location`, cuerpo y errores. La
  única excepción es el `detail` del 406, que decía que la API solo responde con `application/json` y pasa a ser neutro.

Los eventos llevan códigos, no textos: el frontend pone el texto de cada paso en su idioma. No hay porcentajes ni tiempos
estimados, porque no se conocen.

## Capacidades afectadas

- **Nueva:** `processing-progress`, con los pasos, los eventos y el comportamiento del flujo.
- **Modificadas:**
  - `document-api`: `POST /api/documents` elige entre JSON y flujo según `Accept`, y cambia el texto del 406.
  - `local-deployment`: la prueba de humo comprueba el flujo sin llamar al LLM.

## Fuera de este cambio

- El frontend y los textos de cada paso.
- WebSocket, colas y trabajos persistentes.
- Cancelar un procesado.
- Reanudar un flujo cortado.
- Mostrar la respuesta del LLM mientras se genera.
- Cambios en los prompts.
- Un límite propio de subidas simultáneas y un latido en la conexión (decisiones 3 y 5 del diseño).

## Impacto

- **Código:** `document` (pipeline, servicio y API), `processing` (aviso de cada página con OCR) y `extraction` (los puertos
  dicen qué modelo usan).
- **Dependencias, configuración y base de datos:** sin cambios.
- **Compatibilidad:** los métodos actuales de `DocumentPipeline`, `DocumentService` y `PdfTextExtractor` se mantienen.
- **Coste:** ninguno. Se hacen las mismas llamadas al LLM que antes.
