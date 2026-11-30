# QA report: add-pdf-text-extraction

- Fecha: 2026-11-30
- Rama: `change/add-pdf-text-extraction` (código sin commitear en `backend/`)
- Entorno: Java 21 (`/usr/lib/jvm/java-21-openjdk-amd64`), Maven Wrapper, Tesseract 5.5.0 (`/usr/bin/tesseract`, idioma `spa`)
- Evaluación de LLM: no aplica (el cambio no toca extracción, prompts ni modelos). No se hizo ninguna llamada a un LLM.
- Docker Compose: no existe todavía en el repositorio; no se comprobó el arranque.

**Resultado: OK**

## 1. Build y tests

| Comando (desde `backend/`) | Resultado |
|---|---|
| `./mvnw -B -U clean verify` (con red) | BUILD SUCCESS. `Tests run: 382, Failures: 0, Errors: 0, Skipped: 0` |
| `./mvnw -B -Dmaven.repo.local=<scratchpad>/m2fresh clean verify` (repositorio local vacío, todo se descarga desde cero) | BUILD SUCCESS. `Tests run: 382, Failures: 0, Errors: 0, Skipped: 0`. Descargados desde Maven Central: `pdfbox-3.0.8.jar`, `fontbox-3.0.8.jar`, `pdfbox-io-3.0.8.jar` y `jbig2-imageio-3.0.5.jar` |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify` | BUILD SUCCESS. `Tests run: 382, Failures: 0, Errors: 0, Skipped: 0` (esperado: 382) |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B -Pocr clean verify` | BUILD SUCCESS. `Tests run: 383, Failures: 0, Errors: 0, Skipped: 0` (esperado: 383). `Running com.docintel.processing.ocr.TesseractRealOcrTest` / `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.322 s` |

Exclusión de los tests `ocr` en el build por defecto: la única clase con `@Tag("ocr")` es
`backend/src/test/java/com/docintel/processing/ocr/TesseractRealOcrTest.java`. Tras los builds por defecto (con red y offline),
`target/surefire-reports/` no contiene ningún informe de `TesseractRealOcrTest` (sí están `TesseractAvailabilityTest` y
`TesseractCliOcrEngineTest`, que no llevan la etiqueta y usan binarios falsos). Tras el build `-Pocr`: 43 informes XML,
383 tests en total y ninguno con `<failure>`, `<error>` ni `<skipped>`.

## 2. Matriz de trazabilidad: pdf-text-extraction (61 escenarios)

Cada test cita el requisito y el escenario con un comentario `// Spec: pdf-text-extraction / Requirement: ... / Scenario: ...`.
El estado sale de los informes de surefire del build `-Pocr` (se comprobó que cada método aparece como `testcase` y sin fallos).

| # | Requirement | Scenario | Test(s) | Estado |
|---|---|---|---|---|
| 1 | Entrada del procesamiento | Mismo resultado con bytes y con flujo | `NativeTextExtractionTest#mismoResultadoConBytesYConFlujo` | PASA |
| 2 | Entrada del procesamiento | La extensión no cuenta | `NativeTextExtractionTest#laExtensionNoCuenta` | PASA |
| 3 | Entrada del procesamiento | Contenido nulo | `PdfFileValidationTest#contenidoNuloEsUnErrorDeArgumento` | PASA |
| 4 | Resultado tipado del procesamiento | Rechazo como resultado | `PdfFileValidationTest#rechazoComoResultadoSinExcepcion` | PASA |
| 5 | Tamaño máximo del fichero | Un byte por encima del máximo | `PdfFileValidationTest#unBytePorEncimaDelMaximo` | PASA |
| 6 | Tamaño máximo del fichero | Exactamente el máximo | `PdfOpeningTest#exactamenteElMaximoNoSeRechazaPorTamano` | PASA |
| 7 | Tamaño máximo del fichero | Flujo grande leído solo hasta el límite | `PdfFileValidationTest#flujoGrandeLeidoSoloHastaElLimite` | PASA |
| 8 | Firma PDF obligatoria | Fichero ZIP con extensión pdf | `PdfFileValidationTest#ficheroZipConExtensionPdf` | PASA |
| 9 | Firma PDF obligatoria | Fichero vacío | `PdfFileValidationTest#ficheroVacio` | PASA |
| 10 | Firma PDF obligatoria | Firma incompleta | `PdfFileValidationTest#firmaIncompleta` | PASA |
| 11 | Firma PDF obligatoria | Firma precedida de espacio | `PdfFileValidationTest#firmaPrecedidaDeEspacio` | PASA |
| 12 | PDF que exigen contraseña | Contraseña de usuario | `PdfOpeningTest#contrasenaDeUsuario` | PASA |
| 13 | PDF que exigen contraseña | Solo contraseña de propietario | `NativeTextExtractionTest#soloContrasenaDePropietario` | PASA |
| 14 | PDF ilegible | PDF truncado | `PdfOpeningTest#pdfTruncado` | PASA |
| 15 | PDF ilegible | Cabecera seguida de basura | `PdfOpeningTest#cabeceraSeguidaDeBasura` | PASA |
| 16 | Número de páginas | Cero páginas | `PdfOpeningTest#ceroPaginas` | PASA |
| 17 | Número de páginas | Una página por encima del máximo | `PdfOpeningTest#unaPaginaPorEncimaDelMaximo` | PASA |
| 18 | Número de páginas | Exactamente el máximo de páginas | `NativeTextExtractionTest#exactamenteElMaximoDePaginas` | PASA |
| 19 | Orden de las comprobaciones | Grande y además no PDF | `PdfOpeningTest#grandeYAdemasNoPdf` | PASA |
| 20 | Orden de las comprobaciones | Cifrado y además con demasiadas páginas | `PdfOpeningTest#cifradoYAdemasConDemasiadasPaginas` | PASA |
| 21 | Texto nativo por página | Factura de dos páginas con texto nativo | `NativeTextExtractionTest#facturaDeDosPaginasConTextoNativo` | PASA |
| 22 | Texto nativo por página | Caracteres españoles conservados | `NativeTextExtractionTest#caracteresEspanolesConservados` | PASA |
| 23 | Texto nativo por página | Varias líneas | `NativeTextExtractionTest#variasLineas` | PASA |
| 24 | Detección de páginas sin texto útil | Exactamente el umbral | `NativeTextExtractionTest#exactamenteElUmbral` | PASA |
| 25 | Detección de páginas sin texto útil | Un carácter por debajo del umbral | `OcrProcessingTest#unCaracterPorDebajoDelUmbral` | PASA |
| 26 | Detección de páginas sin texto útil | Espacios duros no cuentan | `UsefulTextDetectorTest#espaciosDurosNoCuentan` | PASA |
| 27 | Detección de páginas sin texto útil | Umbral configurado | `NativeTextExtractionTest#umbralConfigurado` | PASA |
| 28 | OCR de las páginas sin texto útil | Página escaneada entre páginas nativas | `OcrProcessingTest#paginaEscaneadaEntrePaginasNativas` | PASA |
| 29 | OCR de las páginas sin texto útil | El texto del OCR sustituye al residual | `OcrProcessingTest#elTextoDelOcrSustituyeAlResidual` | PASA |
| 30 | Límite de tamaño de la imagen renderizada | Página A4 al DPI configurado | `OcrProcessingTest#paginaA4AlDpiConfigurado` | PASA |
| 31 | Límite de tamaño de la imagen renderizada | Página grande con DPI reducido | `OcrProcessingTest#paginaGrandeConDpiReducido` | PASA |
| 32 | Límite de tamaño de la imagen renderizada | Página demasiado grande | `OcrProcessingTest#paginaDemasiadoGrande` | PASA |
| 33 | Límite de tamaño de la imagen renderizada | Límite configurado | `OcrProcessingTest#limiteConfigurado` | PASA |
| 34 | Decodificación de escaneos JBIG2 | Lector JBIG2 registrado | `Jbig2DecoderTest#hayAlMenosUnLectorJbig2RegistradoEnImageIo` | PASA |
| 35 | Fallo del OCR no interrumpe el procesamiento | OCR no disponible | `OcrProcessingTest#ocrNoDisponible` | PASA |
| 36 | Fallo del OCR no interrumpe el procesamiento | OCR falla o agota el tiempo | `OcrProcessingTest#ocrFallaOAgotaElTiempo` | PASA |
| 37 | Fallo del OCR no interrumpe el procesamiento | El OCR lanza una excepción | `OcrProcessingTest#elOcrLanzaUnaExcepcion` | PASA |
| 38 | Fallo del OCR no interrumpe el procesamiento | El renderizado falla | `OcrProcessingTest#elRenderizadoFalla` | PASA |
| 39 | Fallo del OCR no interrumpe el procesamiento | OCR sin texto | `OcrProcessingTest#ocrSinTexto` | PASA |
| 40 | Documento sin texto | Todas las páginas vacías | `OcrProcessingTest#todasLasPaginasVacias` | PASA |
| 41 | Documento sin texto | Una página con texto basta | `OcrProcessingTest#unaPaginaConTextoBasta` | PASA |
| 42 | Metadatos del procesamiento | Metadatos con una página escaneada | `OcrProcessingTest#metadatosConUnaPaginaEscaneada` | PASA |
| 43 | Metadatos del procesamiento | Sin páginas escaneadas | `OcrProcessingTest#sinPaginasEscaneadas` | PASA |
| 44 | Compatibilidad con el contrato del extractor | El mapa pasa las precondiciones del extractor | `ProcessingExtractorContractTest#elMapaPasaLasPrecondicionesDelExtractor` | PASA |
| 45 | Compatibilidad con el contrato del extractor | Todas las páginas vacías pasan las precondiciones | `ProcessingExtractorContractTest#todasLasPaginasVaciasPasanLasPrecondiciones` | PASA |
| 46 | Compatibilidad con el contrato del extractor | Mapa inmutable | `ProcessingModelTest#pageTextsEsInmutableYOrdenado`<br>`NativeTextExtractionTest#mapaInmutableDeUnDocumentoProcesado` | PASA |
| 47 | Adaptador de OCR con Tesseract | Binario inexistente | `TesseractCliOcrEngineTest#binarioInexistente` | PASA |
| 48 | Adaptador de OCR con Tesseract | Binario que termina bien | `TesseractCliOcrEngineTest#binarioQueTerminaBien`<br>`TesseractCliOcrEngineTest#temporalesSoloLegiblesPorElPropietarioYNoRecreados` | PASA |
| 49 | Adaptador de OCR con Tesseract | Entorno del proceso sin secretos | `TesseractCliOcrEngineTest#entornoDelProcesoSinSecretos` | PASA |
| 50 | Adaptador de OCR con Tesseract | Binario que falla | `TesseractCliOcrEngineTest#salidaDeErrorEnormeSoloAportaUnExtracto`<br>`TesseractCliOcrEngineTest#binarioQueFalla` | PASA |
| 51 | Adaptador de OCR con Tesseract | Binario que agota el tiempo | `TesseractCliOcrEngineTest#binarioQueAgotaElTiempo` | PASA |
| 52 | Adaptador de OCR con Tesseract | Tesseract real reconoce una página escaneada | `TesseractRealOcrTest#tesseractRealReconoceUnaPaginaEscaneada` | PASA (perfil -Pocr) |
| 53 | Adaptador de OCR con Tesseract | Tesseract real ausente | `TesseractAvailabilityTest#tesseractRealAusenteSaltaElTestConUnAvisoClaro` | PASA |
| 54 | Configuración del procesamiento | Valores por defecto | `ProcessingConfigurationTest#valoresPorDefecto` | PASA |
| 55 | Configuración del procesamiento | Valores sobrescritos | `ProcessingConfigurationTest#valoresSobrescritos` | PASA |
| 56 | Configuración del procesamiento | Valores no válidos | `ProcessingPropertiesTest#valorNoValidoFallaAlConstruir` | PASA |
| 57 | Configuración del procesamiento | Valor no válido con Spring | `ProcessingConfigurationTest#valorNoValidoConSpring` | PASA |
| 58 | Independencia del módulo de procesamiento | Reglas de arquitectura del módulo | `ArchitectureTest#processingNoDependeDeExtractionValidationNiDeUnSdkDeLlm`<br>`ArchitectureTest#extractionYValidationNoDependenDeProcessing`<br>`ArchitectureTest#soloProcessingDependeDePdfBox` | PASA |
| 59 | Tests del procesamiento sin servicios externos | Build por defecto sin Tesseract ni LLM | `ProcessingTestSetupTest#elBuildPorDefectoExcluyeLosTestsOcr` | PASA |
| 60 | Tests del procesamiento sin servicios externos | Perfil de OCR | `ProcessingTestSetupTest#elPerfilOcrIncluyeLosTestsOcr` | PASA |
| 61 | Tests del procesamiento sin servicios externos | Sin PDF reales en el repositorio | `ProcessingTestSetupTest#noHayPdfRealesEnElRepositorio` | PASA |

Recuento: 61/61 escenarios con al menos un test; 61/61 en verde (60 en el build por defecto y 1, `Tesseract real reconoce una
página escaneada`, en el perfil `-Pocr`). Escenarios sin test: ninguno.

Tests adicionales que citan el requisito pero no un escenario concreto (refuerzan, no cuentan en la matriz):
`PdfOpeningTest#textoNativoNoExtraibleEsIlegibleYNoLlegaAlOcr` (PDF ilegible),
`TesseractCliOcrEngineTest#salidaEstandarHastaElTopeSeAcepta` y `#salidaEstandarPorEncimaDelTopeEsUnFallo` (Adaptador de OCR con Tesseract).

## 3. Regresión: specs vigentes en openspec/specs/

| Capability | Escenarios | Con test | En verde |
|---|---|---|---|
| document-classification | 14 | 14 | 14 |
| extraction-schema | 95 | 95 | 95 |
| field-validation | 62 | 62 | 62 |
| **Total** | **171** | **171** | **171** |

## 4. Tareas

`tasks.md`: 17 casillas marcadas `[x]`, 0 sin marcar.

## 5. OpenSpec

- `bash -ilc 'openspec validate add-pdf-text-extraction --strict'`: `Change 'add-pdf-text-extraction' is valid`
- `bash -ilc 'openspec validate --specs --strict'`: `✓ spec/document-classification`, `✓ spec/extraction-schema`, `✓ spec/field-validation`, `Totals: 3 passed, 0 failed (3 items)`

(Los avisos `bash: no hay control de trabajos en este intérprete de ordenes` vienen de la shell interactiva sin terminal y no afectan.)

## 6. Ficheros PDF y temporales

- `git ls-files '*.pdf' '*.PDF'`: 0 ficheros. `find backend/src -iname '*.pdf'`: 0. Búsqueda en todo el repositorio (sin `target/` ni `.git/`): 0.
- Temporales del OCR: `TesseractCliOcrEngine` crea `ocr-*.png`, `ocr-*.out` y `ocr-*.err` en `workDir` (por defecto `java.io.tmpdir`).
  Tras los cuatro builds (incluido `-Pocr` con Tesseract real), no queda ningún `ocr-*` en `/tmp` (búsqueda hasta profundidad 3) y el
  listado de `/tmp` es idéntico al tomado antes del primer build.

## 7. Camino real PDF escaneado → OCR

Ya está cubierto por un test, así que no se hizo prueba manual: `TesseractRealOcrTest#tesseractRealReconoceUnaPaginaEscaneada`
genera en memoria un PDF con una página escaneada (`TestPdfs.builder().scannedPage("TOTAL 181,50")`), lo procesa con
`PdfTextExtractor` real y `TesseractCliOcrEngine` real (con `ProcessingProperties.defaults()`), y comprueba `Processed`, `source == OCR`
y que el texto contiene `181,50`. Pasa con el perfil `-Pocr` (0.322 s).

## Observaciones

- No hay fallos ni bloqueos.
- El test de Tesseract real solo se ejecuta con `-Pocr`; en el build por defecto ese escenario no se verifica (lo pide así la spec,
  escenario `Build por defecto sin Tesseract ni LLM`).
