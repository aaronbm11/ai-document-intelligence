# Informe de QA: add-processing-progress

- **Fecha:** 2026-12-08. Rama `change/add-processing-progress`, sobre `c90ef14` y con el código sin commitear.
- **Veredicto: LISTO.** Ningún fallo. No se ha llamado al LLM real: el cambio no toca prompts, extracción ni modelos.

## 1. Builds

Desde `backend/`:

| Orden | Resultado | Tests | Tiempo |
|---|---|---|---|
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify` | BUILD SUCCESS | 966, sin fallos, errores ni omitidos | 42 s |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify -Pocr` | BUILD SUCCESS | 967, sin fallos, errores ni omitidos | 42 s |

El test de más es `TesseractRealOcrTest`. Las dos clases `llm` no aparecen en ningún informe de Surefire.

## 2. Tareas y spec

9 de 9 tareas marcadas. `openspec validate add-processing-progress --strict`: `Change 'add-processing-progress' is valid`.

## 3. Prueba de humo

| Ejecución | Código | Tiempo | Contenedores, volumen y red después |
|---|---|---|---|
| `scripts/smoke-compose.sh` | 0, «Prueba de humo superada» | 28 s | ninguno |
| `timeout -s INT 12 scripts/smoke-compose.sh` | 124 | 12,6 s | ninguno |

En la interrumpida, los dos contenedores ya habían arrancado (visto en `docker events`).

## 4. Flujo en la aplicación real, sin LLM

Proyecto aparte (`docintel-qa`, puerto 18091), con la clave vacía comprobada dentro del contenedor antes de enviar ningún PDF.

| Comprobación | Resultado |
|---|---|
| `blanco.pdf` nuevo | `PDF_READING`, `OCR` 1 de 1 y `document` con `created` `true` y `location` |
| El mismo otra vez | Solo `document`, con `created` `false`, `location` `null` y el mismo `id` |
| `factura.pdf` | `PDF_READING`, `CLASSIFICATION` (`anthropic`, `claude-haiku-5-5`) y `error` 503 `llm-not-configured` al final |
| Ese error frente a la respuesta JSON | Iguales |
| `Accept-Language` | `es`: «Proveedor de LLM no configurado»; `en`: «LLM provider not configured», con su `Content-Language` |
| Fichero que no es PDF, con flujo | `PDF_READING` y `error` 422 `file-not-a-pdf` |
| Pidiendo el flujo: sin `file` y multipart mal formado | 400 `invalid-request`, `application/problem+json` |
| Pidiendo el flujo: `application/json` | 415 `unsupported-media-type`, `application/problem+json` |
| Pidiendo el flujo: fichero de 11 MB | 413 `file-too-large`, `application/problem+json`, en español y en inglés |
| `Accept: application/xml`, y `GET` con `text/event-stream` | 406 `not-acceptable`, `application/problem+json` |
| Subida nueva sin `Accept`, con `application/json` y con `*/*` | 201, `application/json` y `Location` |
| Cabeceras del flujo | 200, `text/event-stream`, `Cache-Control: no-store`, `Content-Language`, `Vary: Accept-Language`, sin `Location` |
| Eventos en directo (3 páginas en blanco) | Un aviso de `OCR` cada 0,36 s aproximadamente, no todos al final |
| Desconexión con RST en la página 2 de 8 | El documento se guarda; una sola línea INFO, sin trazas; la segunda subida da `created` `false` |
| `docker compose stop` durante el OCR de 8 páginas | El flujo llega a `document` con `created` `true` y el backend se para en orden |

## 5. Seguridad

- **Eventos `step`:** solo tienen las claves de la spec. Ni texto, ni valores, ni nombres de fichero.
- **Logs del backend:** sin nombres de fichero (se enviaron con `cliente-secreto`), `sk-ant`, contraseña, líneas `ERROR`,
  excepciones ni trazas. Tampoco aparece el texto de `factura.pdf`.
- **Límite de la búsqueda:** la automática cubrió 9 de las 11 líneas de la factura. Las otras dos, el número y el total, van
  en hexadecimal en el PDF y se comprobaron leyendo el log. El test «Factura con un nombre reconocible» sí busca el número.

## 6. No ejecutado

- **Flujo con `EXTRACTION` y `VALIDATION` en la aplicación desplegada:** necesita el LLM. Lo cubren `ProgressStreamTest` y
  `RealServerProgressTest` con un LLM falso.
- **Desconexión durante la clasificación en la aplicación desplegada:** se probó durante el OCR. La de la clasificación la
  cubre `RealServerProgressTest.desconexionDuranteLaClasificacion`.
- **Parada de más de 10 s:** `docker compose stop` corta a los 10 s aunque el servidor espere 30. Es un riesgo ya aceptado en
  `design.md`.

## 7. Demo del usuario y Docker

- `proyectollm-backend-1` (`785bbbfd5224`, arrancado 11:06:32Z) y `proyectollm-postgres-1` (`d61aa60ff4ea`, 11:06:27Z): mismo
  `Id`, mismo `StartedAt` y 0 reinicios antes y después. `.env` no se ha leído y su fecha no cambia.
- Borrados los contenedores, la red, el volumen y la imagen de `docintel-qa`, y su fichero de entorno temporal.
- Volúmenes y redes, como al principio. La imagen `docintel-smoke-backend` ya existía y la prueba de humo la ha reconstruido.
  Puede quedar también caché de construcción de Docker.

## 8. Matriz de trazabilidad

21 requisitos y 51 escenarios, todos con test o comprobación que los cita y que pasa. Faltan: 0. «PASA» es en los dos builds;
la fila del script, en la prueba de humo completa.

| Capacidad | Requisito | Escenario | Test | Resultado |
|---|---|---|---|---|
| document-api | Endpoint de procesamiento de documentos | Factura válida | `DocumentControllerTest.facturaValida`; `DocumentControllerTest.facturaValidaConIdYLocation` | PASA |
| document-api | Errores como Problem Details | Falta la parte file | `DocumentControllerTest.faltaLaParteFile` | PASA |
| document-api | Errores como Problem Details | Multipart mal formado en el servidor real | `RealServerMultipartTest.multipartMalFormadoEnElServidorReal` | PASA |
| document-api | Errores como Problem Details | Petición que no es multipart | `DocumentControllerTest.peticionQueNoEsMultipart` | PASA |
| document-api | Errores como Problem Details | Ruta inexistente | `DocumentControllerTest.rutaInexistente` | PASA |
| document-api | Errores como Problem Details | Método no permitido | `DocumentControllerTest.metodoNoPermitido` | PASA |
| document-api | Errores como Problem Details | Formato de respuesta no admitido sin llamar al LLM | `DocumentControllerTest.formatoDeRespuestaNoAdmitidoSinLlamarAlLlm` | PASA |
| document-api | Errores como Problem Details | Ningún error sale con el formato por defecto de Spring | `DocumentControllerTest.ningunErrorSaleConElFormatoPorDefectoDeSpring` | PASA |
| document-api | Problem Details en inglés | Errores de la petición en inglés | `DocumentControllerTest.erroresDeLaPeticionEnIngles` | PASA |
| document-api | Problem Details en inglés | Fichero demasiado grande en inglés | `DocumentControllerTooLargeTest.ficheroDemasiadoGrandeEnIngles` | PASA |
| document-api | Problem Details en inglés | Un byte por encima del límite en el servidor real en inglés | `RealServerMultipartTest.unBytePorEncimaDelLimiteEnElServidorRealEnIngles` | PASA |
| document-api | Problem Details en inglés | PDF ilegible en inglés | `DocumentControllerTest.pdfIlegibleEnIngles` | PASA |
| document-api | Problem Details en inglés | Fallos del LLM en inglés | `DocumentControllerTest.fallosDelLlmEnIngles` | PASA |
| document-api | Problem Details en inglés | Error interno en inglés | `DocumentControllerTest.errorInternoEnIngles` | PASA |
| document-api | Problem Details en inglés | 404, 405 y 406 en inglés | `DocumentControllerTest.errores404405Y406EnIngles` | PASA |
| document-api | Tablas de mensajes es y en | Mismas claves y ningún texto en blanco | `ProblemMessagesTest.mismasClavesYNingunTextoEnBlanco` | PASA |
| document-api | Tablas de mensajes es y en | Una clave por cada type y por cada código | `ProblemMessagesTest.unaClavePorCadaTypeYPorCadaCodigo` | PASA |
| document-api | Tablas de mensajes es y en | Plantillas que conservan sus argumentos | `ProblemMessagesTest.plantillasQueConservanSusArgumentos` | PASA |
| document-api | Tablas de mensajes es y en | Caracteres no ASCII | `ProblemMessagesTest.caracteresNoAscii` | PASA |
| document-api | Tablas de mensajes es y en | Configuración del MessageSource | `ProblemMessagesTest.configuracionDelMessageSource` | PASA |
| document-api | Tablas de mensajes es y en | El español no depende del idioma del sistema | `ProblemMessagesTest.elEspanolNoDependeDelIdiomaDelSistema` | PASA |
| document-api | Elección entre JSON y flujo de eventos | Peticiones que reciben JSON | `ProgressStreamTest.peticionesQueRecibenJson` | PASA |
| document-api | Elección entre JSON y flujo de eventos | Peticiones que reciben el flujo | `ProgressStreamTest.peticionesQueRecibenElFlujo` | PASA |
| local-deployment | Flujo de eventos en la prueba de humo | Flujo sin clave y flujo de un duplicado | `scripts/smoke-compose.sh` | PASA |
| processing-progress | Avisos de los pasos del procesado | Pasos de una factura | `DocumentServiceTest.pasosDeUnaFactura` | PASA |
| processing-progress | Avisos de los pasos del procesado | Documentos que no pasan por todos los pasos | `DocumentPipelineTest.documentosQueNoPasanPorTodosLosPasos` | PASA |
| processing-progress | Avisos de los pasos del procesado | Duplicado sin pasos | `DocumentServiceTest.duplicadoSinPasos` | PASA |
| processing-progress | Aviso de cada página con OCR | Una página escaneada entre páginas nativas | `DocumentPipelineTest.avisoDeUnaPaginaEscaneadaEntrePaginasNativas` | PASA |
| processing-progress | Aviso de cada página con OCR | Páginas en blanco sin LLM | `DocumentPipelineTest.avisosDePaginasEnBlancoSinLlm` | PASA |
| processing-progress | Aviso de cada página con OCR | Página demasiado grande para el OCR | `OcrProcessingTest.paginaDemasiadoGrandeSinAvisoDeOcr` | PASA |
| processing-progress | Modelo que va a trabajar | Modelos configurados de Claude | `ClaudeConfigurationTest.modeloConfiguradoSinClave`; `ClaudeClassificationConfigurationTest.modeloConfiguradoSinClave` | PASA |
| processing-progress | Modelo que va a trabajar | Datos del modelo en blanco | `LlmModelTest.datosDelModeloEnBlanco` | PASA |
| processing-progress | Fallo de quien escucha | Excepción en el primer aviso | `DocumentServiceTest.excepcionEnElPrimerAviso` | PASA |
| processing-progress | Formato del flujo de eventos | Flujo de una factura nueva | `ProgressStreamTest.flujoDeUnaFacturaNueva` | PASA |
| processing-progress | Datos de cada paso | OCR y modelo desconocido | `ProgressStreamTest.ocrYModeloDesconocido` | PASA |
| processing-progress | Evento final con el documento | Documento nuevo y después duplicado | `ProgressStreamTest.documentoNuevoYDespuesDuplicado` | PASA |
| processing-progress | Evento final con el documento | Documentos sin extracción | `ProgressStreamTest.documentosSinExtraccion` | PASA |
| processing-progress | Evento final con el documento | Documento en inglés | `ProgressStreamTest.documentoEnIngles` | PASA |
| processing-progress | Evento final con el error | Fichero que no es PDF | `ProgressStreamTest.ficheroQueNoEsPdf` | PASA |
| processing-progress | Evento final con el error | Tiempo agotado al extraer, en inglés | `ProgressStreamTest.tiempoAgotadoAlExtraerEnIngles` | PASA |
| processing-progress | Evento final con el error | Excepción inesperada | `ProgressStreamTest.excepcionInesperada` | PASA |
| processing-progress | Un único evento final | Error de Java durante la clasificación | `RealServerProgressTest.errorDeJavaDuranteLaClasificacion` | PASA |
| processing-progress | Un único evento final | Fallo después de guardar | `ProgressStreamTest.falloDespuesDeGuardar` | PASA |
| processing-progress | Errores antes de abrir el flujo | Petición no válida pidiendo el flujo | `ProgressStreamTest.peticionNoValidaPidiendoElFlujo` | PASA |
| processing-progress | Errores antes de abrir el flujo | Fichero demasiado grande pidiendo el flujo | `RealServerMultipartTest.ficheroDemasiadoGrandePidiendoElFlujo` | PASA |
| processing-progress | Eventos en directo | Cada paso espera a que el cliente lo haya visto | `RealServerProgressTest.cadaPasoEsperaAQueElClienteLoHayaVisto` | PASA |
| processing-progress | Eventos en directo | Procesado más largo que el límite asíncrono | `RealServerProgressTest.procesadoMasLargoQueElLimiteAsincrono` | PASA |
| processing-progress | Cliente que se desconecta | Desconexión durante la clasificación | `RealServerProgressTest.desconexionDuranteLaClasificacion` | PASA |
| processing-progress | Flujos simultáneos | Dos subidas a la vez en dos idiomas | `RealServerProgressTest.dosSubidasALaVezEnDosIdiomas` | PASA |
| processing-progress | Parada con un procesado en curso | Parada durante la clasificación | `RealServerProgressTest.paradaDuranteLaClasificacion` | PASA |
| processing-progress | Avisos sin datos del documento | Factura con un nombre reconocible | `ProgressStreamTest.facturaConUnNombreReconocible` | PASA |
