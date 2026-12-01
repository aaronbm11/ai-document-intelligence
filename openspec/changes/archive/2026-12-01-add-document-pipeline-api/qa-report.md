# Informe de QA: add-document-pipeline-api

- **Fecha:** 2026-12-01
- **Rama:** `change/add-document-pipeline-api` (código sin commitear)
- **Revisión de código:** APROBADO (code-reviewer)
- **Resultado:** OK

## 1. Build y tests (desde `backend/`)

| # | Comando | Resultado |
|---|---------|-----------|
| 1 | `env -u ANTHROPIC_API_KEY ./mvnw -B clean verify` (con red) | BUILD SUCCESS. `Tests run: 681, Failures: 0, Errors: 0, Skipped: 0`. 0 clases `*LiveSmoke*` en `target/surefire-reports`. 20,6 s |
| 2 | `env -u ANTHROPIC_API_KEY ./mvnw -o -B -Pocr clean verify` | BUILD SUCCESS. `Tests run: 682, Failures: 0, Errors: 0, Skipped: 0`. 0 clases `*LiveSmoke*`. 21,2 s |
| 3 | `env -u ANTHROPIC_API_KEY ./mvnw -o -B -Pllm -Dgroups=llm test` | BUILD SUCCESS. `Tests run: 2, Failures: 0, Errors: 0, Skipped: 2` (`ClaudeClassifierLiveSmokeTest` y `ClaudeLiveSmokeTest` abortados por falta de clave, sin llamadas) |
| 4 | `set -a; . ../.env; set +a; ./mvnw -o -B -Pllm -Dtest=ClaudeClassifierLiveSmokeTest -Dsurefire.failIfNoSpecifiedTests=false test` (una sola vez, autorizada por el usuario) | BUILD SUCCESS. `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0` |

No hay líneas `[WARNING]` en el log del build 1. El proyecto todavía no tiene Docker Compose, así que el arranque se ha
comprobado con el jar (sección 3).

## 2. Llamada real autorizada (clasificador)

Solo se ha ejecutado `ClaudeClassifierLiveSmokeTest`: una invocación a `classify` con la factura sintética
`F-2026/001`. `ClaudeLiveSmokeTest` (extracción) no se ha ejecutado con clave: su informe de surefire es el del paso 3
(17:29:38, `skipped="1"`). No ha habido reintentos manuales.

Log INFO literal:

```
17:30:05.869 [main] INFO com.docintel.extraction.adapter.claude.ClaudeDocumentClassifier -- Clasificación completada: candidatos=[INVOICE], modelo=claude-haiku-5-5, prompt=classification/v1, tokens de entrada=1075, tokens de salida=92, latencia=3196 ms, coste estimado=0.00015350 USD
```

| Métrica | Valor |
|---------|-------|
| Candidatos | `[INVOICE]` (correcto) |
| Modelo | `claude-haiku-5-5` |
| Prompt | `classification/v1` |
| Tokens de entrada / salida | 1075 / 92 |
| Latencia | 3196 ms |
| Coste estimado | 0,00015350 USD |

El esquema de clasificación lo ha aceptado la API: no ha habido error 400.

Fugas de la clave: `grep -c 'sk-ant-'` da 0 en el log de Maven y 0 en `target/surefire-reports`. Además, una búsqueda
literal del valor real de la clave (sin mostrarla) da 0 coincidencias en los logs, en los informes y en los ficheros
del repositorio.

Nota: `ClaudeProperties.defaults()` tiene `maxRetries=2`, así que el SDK reintentaría solo ante un 429, un 5xx o un
error de conexión. En esta ejecución la primera respuesta fue correcta, así que hubo una sola petición.

## 3. Arranque real del jar sin clave

`env -u ANTHROPIC_API_KEY java -Djava.io.tmpdir=<scratch>/tmpdir -jar target/backend-0.0.1-SNAPSHOT.jar --server.port=33241`.
Arranca en 1,6 s (`Tomcat started on port 33241`, escuchando en 127.0.0.1).

| Caso | Petición | Respuesta |
|------|----------|-----------|
| Fichero no PDF | `-F file=@nota.txt;type=application/pdf` | **422** `application/problem+json` `{"detail":"El fichero no empieza por la firma %PDF- de un documento PDF.","instance":"/api/documents","status":422,"title":"El fichero no es un PDF","type":"urn:docintel:problem:file-not-a-pdf","code":"NOT_A_PDF"}` |
| Sin la parte `file` | `-F otro=@nota.txt` | **400** `{"detail":"La petición debe ser multipart/form-data con el fichero PDF en la parte 'file'.","instance":"/api/documents","status":400,"title":"Petición no válida","type":"urn:docintel:problem:invalid-request"}` |
| `application/json` | `-H 'Content-Type: application/json' -d '{"a":1}'` | **415** con `Accept: multipart/form-data`: `{"detail":"La petición debe enviarse como multipart/form-data.","instance":"/api/documents","status":415,"title":"Tipo de contenido no admitido","type":"urn:docintel:problem:unsupported-media-type"}` |
| Más de 10 MiB | 11 000 000 bytes | **413** `{"detail":"El fichero supera el tamaño máximo permitido.","instance":"/api/documents","status":413,"title":"Fichero demasiado grande","type":"urn:docintel:problem:file-too-large","code":"TOO_LARGE"}` |
| PDF con texto (generado con PDFBox 3.0.8, 1 página) | `-F file=@texto.pdf;type=application/pdf` | **503** `{"detail":"El servicio no está configurado: falta la clave del proveedor de LLM.","instance":"/api/documents","status":503,"title":"Proveedor de LLM no configurado","type":"urn:docintel:problem:llm-not-configured","stage":"CLASSIFICATION","reason":"NOT_CONFIGURED","retryable":false}`, sin `Retry-After` |

Log de la aplicación para el 503 (sin llamada de red: `llamadas al LLM=0`, y `ss` no muestra conexiones salientes del proceso):

```
WARN ... c.d.e.a.claude.ClaudeDocumentClassifier  : Clasificación fallida: motivo=NOT_CONFIGURED, El clasificador de Claude no está configurado: falta la variable de entorno ANTHROPIC_API_KEY
WARN ... com.docintel.document.DocumentPipeline   : Documento fallido: etapa=CLASSIFICATION, motivo=NOT_CONFIGURED, reintentable=false, llamadas al LLM=0, tokens de entrada=0, tokens de salida=0, coste estimado=0 USD
```

Parada con SIGTERM: `Graceful shutdown complete`. No queda ningún fichero en `tomcat.33241.*/work/Tomcat/localhost/ROOT`
ni en todo el `java.io.tmpdir` usado (tampoco antes de parar), así que el multipart no ha escrito temporales.
Observación (no es un defecto): Tomcat añade `Connection: close` a las respuestas 400, 413 y 503, que es su
comportamiento estándar con esos códigos.

## 4. Matriz de trazabilidad (97 escenarios de los cinco deltas)

Estado tomado de `target/surefire-reports`: de la ejecución 2 (`-Pocr clean verify`, 682 tests) y, para
`ClaudeClassifierLiveSmokeTest`, de la llamada real (paso 4).

| Capability | Requirement | Scenario | Test(s) | Estado |
|------------|-------------|----------|---------|--------|
| claude-classification | Adaptador de Claude para el clasificador | Factura clasificada | ClaudeDocumentClassifierTest.facturaClasificada [PASS] | PASA |
| claude-classification | Adaptador de Claude para el clasificador | Clasificación ambigua conservada | ClaudeDocumentClassifierTest.clasificacionAmbiguaConservada [PASS] | PASA |
| claude-classification | Adaptador de Claude para el clasificador | Texto vacío rechazado sin llamada | ClaudeDocumentClassifierTest.textoVacioRechazadoSinLlamada [PASS] | PASA |
| claude-classification | Adaptador de Claude para el clasificador | Fallo del SDK al crear el cliente | ClaudeDocumentClassifierTest.falloDelSdkAlCrearElCliente [PASS] | PASA |
| claude-classification | Petición de clasificación | Cuerpo con la configuración por defecto | ClaudeDocumentClassifierTest.cuerpoConLaConfiguracionPorDefecto [PASS] | PASA |
| claude-classification | Petición de clasificación | Configuración de clasificación sobrescrita | ClaudeDocumentClassifierTest.configuracionDeClasificacionSobrescrita [PASS] | PASA |
| claude-classification | Petición de clasificación | Intento de inyección neutralizado | ClaudeDocumentClassifierTest.intentoDeInyeccionNeutralizado [PASS] | PASA |
| claude-classification | Esquema de clasificación | Palabras clave admitidas | ClaudeClassificationSchemaTest.palabrasClaveAdmitidas [PASS] | PASA |
| claude-classification | Esquema de clasificación | Tipos alineados con el catálogo | ClaudeClassificationSchemaTest.tiposAlineadosConElCatalogo [PASS] | PASA |
| claude-classification | Prompt de clasificación versionado | Frases obligatorias de clasificación | ClassificationPromptTest.frasesObligatoriasDeClasificacion [PASS] | PASA |
| claude-classification | Prompt de clasificación versionado | Versión de prompt de clasificación inexistente | ClassificationPromptTest.elCatalogoRechazaUnaVersionDeClasificacionInexistente [PASS]; ClaudeDocumentClassifierTest.versionDePromptDeClasificacionInexistente [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Bloque de pensamiento ignorado | ClaudeDocumentClassifierTest.bloqueDePensamientoIgnorado [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Candidatos vacíos | ClaudeDocumentClassifierTest.candidatosVacios [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Candidatos duplicados | ClaudeDocumentClassifierTest.candidatosDuplicados [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Tipo fuera del catálogo | ClaudeDocumentClassifierTest.tipoFueraDelCatalogo [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Motivo en blanco | ClaudeDocumentClassifierTest.motivoEnBlanco [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Texto que no es JSON | ClaudeDocumentClassifierTest.textoQueNoEsJson [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Respuesta sin texto | ClaudeDocumentClassifierTest.respuestaSinTexto [PASS] | PASA |
| claude-classification | Interpretación de la respuesta de clasificación | Salida truncada o rechazada | ClaudeDocumentClassifierTest.salidaTruncadaORechazada [PASS] | PASA |
| claude-classification | Errores HTTP y de red de la clasificación | Límite de peticiones persistente | ClaudeDocumentClassifierTest.limiteDePeticionesPersistente [PASS] | PASA |
| claude-classification | Errores HTTP y de red de la clasificación | Clave rechazada | ClaudeDocumentClassifierTest.claveRechazada [PASS] | PASA |
| claude-classification | Errores HTTP y de red de la clasificación | Conexión rechazada | ClaudeDocumentClassifierTest.conexionRechazada [PASS] | PASA |
| claude-classification | Metadatos y coste de la clasificación | Metadatos completos con Haiku | ClaudeDocumentClassifierTest.metadatosCompletosConHaiku [PASS]; CostEstimatorTest.costeDeUnaClasificacionConHaiku [PASS] | PASA |
| claude-classification | Metadatos y coste de la clasificación | Modelo en blanco en la respuesta | ClaudeDocumentClassifierTest.modeloEnBlancoEnLaRespuesta [PASS] | PASA |
| claude-classification | Metadatos y coste de la clasificación | Modelo de clasificación sin precio | ClaudeDocumentClassifierTest.modeloDeClasificacionSinPrecio [PASS] | PASA |
| claude-classification | Clasificación sin clave y sin datos en el log | Sin clave | ClaudeDocumentClassifierTest.sinClave [PASS]; ClaudeDocumentClassifierTest.sinClaveYTextoVacio [PASS] | PASA |
| claude-classification | Clasificación sin clave y sin datos en el log | Sin clave y texto vacío | ClaudeDocumentClassifierTest.sinClaveYTextoVacio [PASS] | PASA |
| claude-classification | Clasificación sin clave y sin datos en el log | Clasificación correcta sin datos en el log | ClaudeDocumentClassifierTest.clasificacionCorrectaSinDatosEnElLog [PASS] | PASA |
| claude-classification | Configuración de la clasificación | Valores por defecto de la clasificación | ClaudeClassificationConfigurationTest.valoresPorDefectoDeLaClasificacion [PASS] | PASA |
| claude-classification | Configuración de la clasificación | Valores por defecto sin Spring | ClaudeClassificationPropertiesTest.valoresPorDefectoSinSpring [PASS] | PASA |
| claude-classification | Configuración de la clasificación | Configuración compartida | ClaudeClassificationConfigurationTest.configuracionCompartida [PASS] | PASA |
| claude-classification | Configuración de la clasificación | Valores de clasificación no válidos | ClaudeClassificationPropertiesTest.valoresDeClasificacionNoValidos [PASS] | PASA |
| claude-classification | Configuración de la clasificación | Valor de clasificación no válido con Spring | ClaudeClassificationConfigurationTest.valorDeClasificacionNoValidoConSpring [PASS] | PASA |
| claude-classification | Prueba real del clasificador | Prueba real del clasificador con confirmación del usuario | ClaudeClassifierLiveSmokeTest.clasificaLaFacturaConLaApiReal [PASS] | PASA |
| claude-extraction | Tests del adaptador sin LLM real | Build por defecto sin la prueba real | ClaudeTestSetupTest.elBuildPorDefectoExcluyeLaPruebaReal [PASS]; ClaudeTestSetupTest.laPruebaRealDelClasificadorLlevaLaEtiquetaLlm [PASS] | PASA |
| claude-extraction | Tests del adaptador sin LLM real | Perfil de OCR sin la prueba real | ClaudeTestSetupTest.elPerfilOcrExcluyeLaPruebaReal [PASS]; ClaudeTestSetupTest.laPruebaRealDelClasificadorLlevaLaEtiquetaLlm [PASS] | PASA |
| claude-extraction | Tests del adaptador sin LLM real | Perfil llm sin clave | ClaudeClassifierLiveSmokeTest.clasificaLaFacturaConLaApiReal [PASS]; ClaudeLiveSmokeTest.extraeLaFacturaConLaApiReal [SKIP]; ClaudeTestSetupTest.elPerfilLlmIncluyeLaPruebaRealYExcluyeLosTestsOcr [PASS] | PASA |
| claude-extraction | Tests del adaptador sin LLM real | Prueba real con confirmación del usuario | ClaudeLiveSmokeTest.extraeLaFacturaConLaApiReal [SKIP] | SALTADO |
| document-api | Endpoint de procesamiento de documentos | Factura válida | DocumentControllerTest.facturaValida [PASS] | PASA |
| document-api | Contrato JSON de la respuesta | Valores tipados de la factura | DocumentControllerTest.valoresTipadosDeLaFactura [PASS] | PASA |
| document-api | Contrato JSON de la respuesta | Importe con muchas cifras sin perder precisión | DocumentControllerTest.importeConMuchasCifrasSinPerderPrecision [PASS] | PASA |
| document-api | Contrato JSON de la respuesta | Valores tipados del albarán | DocumentControllerTest.valoresTipadosDelAlbaran [PASS] | PASA |
| document-api | Contrato JSON de la respuesta | Hallazgos, incidencias y avisos en la respuesta | DocumentControllerTest.hallazgosIncidenciasYAvisosEnLaRespuesta [PASS] | PASA |
| document-api | Contrato JSON de la respuesta | Sin texto de las páginas | DocumentControllerTest.sinTextoDeLasPaginas [PASS] | PASA |
| document-api | Estados de negocio con 200 | Contrato no soportado | DocumentControllerTest.contratoNoSoportado [PASS] | PASA |
| document-api | Estados de negocio con 200 | Documento ambiguo | DocumentControllerTest.documentoAmbiguo [PASS] | PASA |
| document-api | Estados de negocio con 200 | Documento sin texto | DocumentControllerTest.documentoSinTexto [PASS] | PASA |
| document-api | Errores como Problem Details | Falta la parte file | DocumentControllerTest.faltaLaParteFile [PASS] | PASA |
| document-api | Errores como Problem Details | Multipart mal formado en el servidor real | RealServerMultipartTest.multipartMalFormadoEnElServidorReal [PASS] | PASA |
| document-api | Errores como Problem Details | Petición que no es multipart | DocumentControllerTest.peticionQueNoEsMultipart [PASS] | PASA |
| document-api | Fichero demasiado grande | Límites por defecto alineados | MultipartLimitsTest.limitesPorDefectoAlineados [PASS] | PASA |
| document-api | Fichero demasiado grande | Un byte por encima del límite en el servidor real | RealServerMultipartTest.unBytePorEncimaDelLimiteEnElServidorReal [PASS] | PASA |
| document-api | Fichero demasiado grande | Exactamente el límite en el servidor real | RealServerMultipartTest.exactamenteElLimiteEnElServidorReal [PASS] | PASA |
| document-api | Fichero demasiado grande | Rechazo TOO_LARGE del procesado | DocumentControllerTooLargeTest.rechazoTooLargeDelProcesado [PASS] | PASA |
| document-api | Fichero no procesable | Rechazos del PDF | DocumentControllerTest.rechazosDelPdf [PASS] | PASA |
| document-api | Fichero no procesable | Fichero vacío | DocumentControllerTest.ficheroVacio [PASS] | PASA |
| document-api | Fallos del proveedor de LLM | Tabla de motivos | DocumentControllerTest.tablaDeMotivos [PASS] | PASA |
| document-api | Fallos del proveedor de LLM | Retry-After solo si es reintentable | DocumentControllerTest.retryAfterSoloSiEsReintentable [PASS] | PASA |
| document-api | Fallos del proveedor de LLM | Fallo en la etapa de extracción | DocumentControllerTest.falloEnLaEtapaDeExtraccion [PASS] | PASA |
| document-api | Error interno genérico | Excepción inesperada en el pipeline | DocumentControllerTest.excepcionInesperadaEnElPipeline [PASS] | PASA |
| document-api | Demo local protegida | Solo en local | MultipartLimitsTest.soloEnLocal [PASS] | PASA |
| document-api | Demo local protegida | Sin clave no se llama al proveedor | NoApiKeyTest.sinClaveNoSeLlamaAlProveedor [PASS] | PASA |
| document-api | Extremo a extremo con el servidor falso | Factura de principio a fin | EndToEndWithFakeApiTest.facturaDePrincipioAFin [PASS] | PASA |
| document-classification | Contrato del clasificador de documentos | Clasificación con el clasificador falso | DocumentClassifierContractTest.clasificacionConElClasificadorFalso [PASS] | PASA |
| document-classification | Contrato del clasificador de documentos | Metadatos de la clasificación | DocumentClassifierContractTest.metadatosDeLaClasificacion [PASS] | PASA |
| document-classification | Contrato del clasificador de documentos | Texto por página vacío rechazado | DocumentClassifierContractTest.elClasificadorFalsoAplicaLaComprobacionSinRegistrar [PASS]; DocumentClassifierContractTest.textoPorPaginaVacioRechazado [PASS] | PASA |
| document-classification | Contrato del clasificador de documentos | Salida sin clasificación rechazada | DocumentClassifierContractTest.salidaSinClasificacionRechazada [PASS] | PASA |
| document-classification | Contrato del clasificador de documentos | Fallo del clasificador | DocumentClassifierContractTest.falloDelClasificador [PASS] | PASA |
| document-pipeline | Flujo completo de un documento | Factura válida de principio a fin | DocumentPipelineTest.facturaValidaDePrincipioAFin [PASS] | PASA |
| document-pipeline | Flujo completo de un documento | Factura con total incoherente | DocumentPipelineTest.facturaConTotalIncoherente [PASS] | PASA |
| document-pipeline | Flujo completo de un documento | Albarán validado con su validador | DocumentPipelineTest.albaranValidadoConSuValidador [PASS] | PASA |
| document-pipeline | Flujo completo de un documento | Cita en una página fuera del extracto | DocumentPipelineTest.citaEnUnaPaginaFueraDelExtracto [PASS] | PASA |
| document-pipeline | PDF rechazado sin llamar al LLM | Fichero que no es PDF | DocumentPipelineTest.ficheroQueNoEsPdf [PASS] | PASA |
| document-pipeline | PDF rechazado sin llamar al LLM | PDF cifrado | DocumentPipelineTest.pdfCifrado [PASS] | PASA |
| document-pipeline | Documento sin texto sin llamar al LLM | Dos páginas en blanco | DocumentPipelineTest.dosPaginasEnBlanco [PASS] | PASA |
| document-pipeline | Extracto para la clasificación | Primera página vacía | DocumentPipelineTest.primeraPaginaVacia [PASS] | PASA |
| document-pipeline | Extracto para la clasificación | Página larga recortada | ClassificationExcerptTest.paginaLargaRecortada [PASS] | PASA |
| document-pipeline | Extracto para la clasificación | Corte sin partir un par sustituto | ClassificationExcerptTest.corteSinPartirUnParSustituto [PASS] | PASA |
| document-pipeline | Extracto para la clasificación | Página exactamente en el límite | ClassificationExcerptTest.paginaExactamenteEnElLimite [PASS] | PASA |
| document-pipeline | Configuración del extracto | Valores por defecto del extracto | DocumentConfigurationTest.valoresPorDefectoDelExtracto [PASS] | PASA |
| document-pipeline | Configuración del extracto | Límites del extracto | ClassificationExcerptTest.limitesNoValidosDelExtracto [PASS]; ClassificationExcerptTest.limitesValidosDelExtracto [PASS] | PASA |
| document-pipeline | Configuración del extracto | Valor del extracto no válido con Spring | DocumentConfigurationTest.valorDelExtractoNoValidoConSpring [PASS] | PASA |
| document-pipeline | Documentos no soportados y ambiguos | Contrato no soportado | DocumentPipelineTest.contratoNoSoportado [PASS] | PASA |
| document-pipeline | Documentos no soportados y ambiguos | Albarán-factura ambiguo | DocumentPipelineTest.albaranFacturaAmbiguo [PASS] | PASA |
| document-pipeline | Invariantes del resultado completado | Combinaciones no válidas | PipelineResultTest.combinacionesNoValidas [PASS] | PASA |
| document-pipeline | Fallos del LLM en el pipeline | Clasificador no configurado | DocumentPipelineTest.clasificadorNoConfigurado [PASS] | PASA |
| document-pipeline | Fallos del LLM en el pipeline | Límite de peticiones al clasificar | DocumentPipelineTest.limiteDePeticionesAlClasificar [PASS] | PASA |
| document-pipeline | Fallos del LLM en el pipeline | Tiempo agotado al extraer | DocumentPipelineTest.tiempoAgotadoAlExtraer [PASS] | PASA |
| document-pipeline | Fallos del LLM en el pipeline | Salida truncada con metadatos | DocumentPipelineTest.salidaTruncadaConMetadatos [PASS] | PASA |
| document-pipeline | Fallos del LLM en el pipeline | Excepción inesperada propagada | DocumentPipelineTest.excepcionInesperadaPropagada [PASS] | PASA |
| document-pipeline | Metadatos acumulados | Clasificación y extracción sumadas | DocumentPipelineTest.clasificacionYExtraccionSumadas [PASS]; PipelineResultTest.totalesDeClasificacionYExtraccion [PASS] | PASA |
| document-pipeline | Metadatos acumulados | Una llamada sin precio | DocumentPipelineTest.unaLlamadaSinPrecio [PASS]; PipelineResultTest.totalesConUnaLlamadaSinPrecio [PASS] | PASA |
| document-pipeline | Metadatos acumulados | Llamadas sin metadatos | DocumentPipelineTest.llamadasSinMetadatos [PASS]; PipelineResultTest.totalesSinLlamadas [PASS] | PASA |
| document-pipeline | Registro del pipeline sin datos del documento | Log de una factura completada | DocumentPipelineTest.logDeUnaFacturaCompletada [PASS] | PASA |
| document-pipeline | Registro del pipeline sin datos del documento | Log de un rechazo | DocumentPipelineTest.logDeUnRechazo [PASS] | PASA |
| document-pipeline | Registro del pipeline sin datos del documento | Log de un fallo | DocumentPipelineTest.logDeUnFallo [PASS] | PASA |
| document-pipeline | Independencia del módulo document | Reglas de arquitectura de document | ArchitectureTest.documentNoDependeDeLosAdaptadoresDeExtraction [PASS]; ArchitectureTest.elNucleoDeDocumentNoDependeDeSpringJacksonNiDelSdk [PASS]; ArchitectureTest.ningunModuloDependeDeDocument [PASS]; ArchitectureTest.soloDocumentApiUsaSpringWebYServlet [PASS] | PASA |

**Resumen:** 97 escenarios, todos con al menos un test que cita `Spec / Requirement / Scenario`. 96 PASAN y 1 queda
SALTADO a propósito: «Prueba real con confirmación del usuario» (`claude-extraction`, `ClaudeLiveSmokeTest`). No ha
cambiado de comportamiento, la tarea 12.1 dice que no se ejecute con clave y el orquestador no ha autorizado esa
llamada. Sin clave aborta sin coste (paso 3).

| Capability (delta) | Escenarios | Pasan | Saltados | Sin test |
|--------------------|-----------:|------:|---------:|---------:|
| claude-classification | 34 | 34 | 0 | 0 |
| claude-extraction (MODIFIED) | 4 | 3 | 1 | 0 |
| document-api | 25 | 25 | 0 | 0 |
| document-classification (ADDED) | 5 | 5 | 0 | 0 |
| document-pipeline | 29 | 29 | 0 | 0 |
| **Total** | **97** | **96** | **1** | **0** |

### Regresión de las specs vigentes (`openspec/specs/`)

| Capability | Escenarios | Pasan | Saltados | Sin test |
|------------|-----------:|------:|---------:|---------:|
| claude-extraction | 69 | 68 | 1 (`ClaudeLiveSmokeTest`, el mismo de arriba) | 0 |
| document-classification | 14 | 14 | 0 | 0 |
| extraction-schema | 101 | 101 | 0 | 0 |
| field-validation | 62 | 62 | 0 | 0 |
| pdf-text-extraction | 61 | 61 | 0 | 0 |

## 5. Tareas

`tasks.md`: 21 tareas `- [x]` y 0 `- [ ]`.

## 6. OpenSpec

- `bash -ilc 'openspec validate add-document-pipeline-api --strict'` → `Change 'add-document-pipeline-api' is valid`
- `bash -ilc 'openspec validate --specs --strict'` → `Totals: 5 passed, 0 failed (5 items)`

## 7. Higiene

- `.env`: no está en `git ls-files`, está ignorado (`.gitignore:1:.env`) y no aparece en el historial (`git log --all -- .env` vacío).
- Claves en ficheros versionados o sin versionar no ignorados: solo hay claves falsas (`sk-ant-test-0000` ×58,
  `sk-ant-tést-0000` ×2) y el prefijo `sk-ant-` suelto ×2 en documentación. El valor real de la clave no aparece en ningún fichero.
- Ficheros `.pdf` en el repositorio (versionados o sin versionar no ignorados): 0. El PDF de la prueba con curl se
  generó en el scratchpad, fuera del repositorio.

## Conclusión

El build está en verde en los tres perfiles (681 / 682 / 2 saltados), la llamada real del clasificador es correcta
(INVOICE, 0,0001535 USD) y los cinco casos HTTP del jar real dan el código esperado sin temporales. Los 97 escenarios
tienen test, las 21 tareas están marcadas, OpenSpec valida en modo estricto y la higiene es correcta.
