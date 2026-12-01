# Informe de QA: add-claude-extractor

- **Fecha:** 2026-12-01
- **Rama:** `change/add-claude-extractor` (código sin commitear)
- **Responsable:** qa-evaluator (paso 6)
- **Resultado:** OK. Condición pendiente: la casilla 6.2 de `tasks.md` sigue sin marcar, pero lo que pedía ya se ha verificado (ver «Tareas»).

## 1. Build y tests

Todos los comandos se lanzan desde `backend/`.

| # | Comando | Resultado |
|---|---------|-----------|
| 1 | `env -u ANTHROPIC_API_KEY ./mvnw -B clean verify` (con red) | `BUILD SUCCESS`. `Tests run: 539, Failures: 0, Errors: 0, Skipped: 0`. `com.anthropic:anthropic-java:3.15.0` se resuelve (está en `~/.m2`). Ningún fichero `*LiveSmoke*` en `target/surefire-reports` (56 informes XML). |
| 2 | `env -u ANTHROPIC_API_KEY ./mvnw -o -B -Pocr clean verify` | `BUILD SUCCESS`. `Tests run: 540, Failures: 0, Errors: 0, Skipped: 0`. Se ejecuta `TesseractRealOcrTest` (1 test, pasa). Ningún `*LiveSmoke*` en `target/surefire-reports`. |
| 3 | `env -u ANTHROPIC_API_KEY ./mvnw -o -B -Pllm -Dtest=ClaudeLiveSmokeTest -Dsurefire.failIfNoSpecifiedTests=false test` | `BUILD SUCCESS`. `Tests run: 1, Failures: 0, Errors: 0, Skipped: 1`. Motivo literal: `org.opentest4j.TestAbortedException: ANTHROPIC_API_KEY no está definida: se omite la prueba real con Claude (no se ha llamado a la API)`. No hubo ninguna llamada. El entorno no bloqueó el comando. |
| 4 | `set -a; . ../.env; set +a; ./mvnw -o -B -Pllm -Dtest=ClaudeLiveSmokeTest -Dsurefire.failIfNoSpecifiedTests=false test` (**la única llamada real autorizada**, ejecutada una vez) | `BUILD SUCCESS`. `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0` (18,30 s). |
| 5 | `bash -ilc 'openspec validate add-claude-extractor --strict'` | `Change 'add-claude-extractor' is valid` |
| 6 | `bash -ilc 'openspec validate --specs --strict'` | `Totals: 4 passed, 0 failed (4 items)` (document-classification, extraction-schema, field-validation, pdf-text-extraction) |

No hay Docker Compose en este cambio: no se comprueba el arranque.

## 2. Prueba real con Claude (ClaudeLiveSmokeTest)

Antes de lanzarla comprobé que solo hay una invocación a `extract` en `ClaudeLiveSmokeTest.java` y que el perfil `llm` del pom solo cambia `excludedGroups` a `ocr`. Con `-Dtest=ClaudeLiveSmokeTest` solo se ejecuta esa clase. Se lanzó una sola vez y no hubo reintentos.

Línea INFO que registra el adaptador (literal):

```
INFO com.docintel.extraction.adapter.claude.ClaudeDocumentExtractor -- Extracción INVOICE completada: modelo=claude-opus-5-5, prompt=invoice/v1, tokens de entrada=2380, tokens de salida=1083, latencia=17764 ms, coste estimado=0.031180 USD
```

| Métrica | Valor |
|---------|-------|
| Tipo | INVOICE (factura sintética `F-2026/001`) |
| Modelo (de la respuesta) | `claude-opus-5-5` |
| Versión del prompt | `invoice/v1` |
| Tokens de entrada / salida | 2380 / 1083 |
| Latencia | 17 764 ms |
| Coste estimado | 0,031180 USD. Cuadra con los precios por defecto: 2380 × 4 + 1083 × 20 = 31 180 µUSD |
| Aserciones | número `F-2026/001`, total `181.50`, modelo que empieza por `claude-opus-5-5`, tokens > 0 y coste > 0: todas pasan |

Riesgo conocido de la tarea 1.1 (límite de 16 parámetros con tipos unión): **no se ha materializado**. La API aceptó el esquema derivado de la factura sin devolver un 400.

`grep -c 'sk-ant-'` sobre el log de la ejecución y sobre los informes de surefire de la clase da 0 en los tres ficheros.

## 3. Matriz de trazabilidad (deltas del cambio: 77 escenarios)

Se ha calculado cruzando los comentarios `// Spec: <capability> / Requirement: <req> / Scenario: <esc>` de `backend/src/test` con los XML de surefire del build `-Pocr` (el más completo). La fila 76 se ha verificado además con el comando 3 y la fila 77 con el comando 4.

| # | Capability | Requirement | Scenario | Test(s) | Estado |
|---|------------|-------------|----------|---------|--------|
| 1 | claude-extraction | Adaptador de Claude para el contrato del extractor | Factura extraída | `ClaudeDocumentExtractorTest#facturaExtraida` | PASA |
| 2 | claude-extraction | Adaptador de Claude para el contrato del extractor | Albarán extraído | `ClaudeDocumentExtractorTest#albaranExtraido` | PASA |
| 3 | claude-extraction | Adaptador de Claude para el contrato del extractor | Tipo no soportado rechazado sin llamada | `ClaudeDocumentExtractorTest#tipoNoSoportadoRechazadoSinLlamada` | PASA |
| 4 | claude-extraction | Adaptador de Claude para el contrato del extractor | Fallo del SDK al crear el cliente | `ClaudeDocumentExtractorTest#falloDelSdkAlCrearElCliente` | PASA |
| 5 | claude-extraction | Petición a la Messages API | Cuerpo con la configuración por defecto | `ClaudeDocumentExtractorTest#cuerpoConLaConfiguracionPorDefecto` | PASA |
| 6 | claude-extraction | Petición a la Messages API | Cuerpo de un albarán | `ClaudeDocumentExtractorTest#cuerpoDeUnAlbaran` | PASA |
| 7 | claude-extraction | Petición a la Messages API | Configuración sobrescrita en la petición | `ClaudeDocumentExtractorTest#configuracionSobrescritaEnLaPeticion` | PASA |
| 8 | claude-extraction | Texto del documento delimitado | Páginas en orden | `ClaudeDocumentExtractorTest#paginasEnOrden; DocumentRendererTest#paginasEnOrden` | PASA |
| 9 | claude-extraction | Texto del documento delimitado | Página vacía incluida | `ClaudeDocumentExtractorTest#paginaVaciaIncluida; DocumentRendererTest#paginaVaciaIncluida` | PASA |
| 10 | claude-extraction | Texto del documento delimitado | Intento de inyección en el texto | `ClaudeDocumentExtractorTest#intentoDeInyeccionEnElTexto; DocumentRendererTest#intentoDeInyeccionEnElTexto` | PASA |
| 11 | claude-extraction | Texto del documento delimitado | Otros caracteres intactos | `ClaudeDocumentExtractorTest#otrosCaracteresIntactos; DocumentRendererTest#otrosCaracteresIntactos` | PASA |
| 12 | claude-extraction | Prompts versionados | Frases obligatorias | `PromptsTest#frasesObligatorias` | PASA |
| 13 | claude-extraction | Prompts versionados | Propiedades del esquema presentes en el prompt | `PromptsTest#propiedadesDelEsquemaPresentesEnElPrompt` | PASA |
| 14 | claude-extraction | Prompts versionados | Versión de prompt inexistente | `ClaudeDocumentExtractorTest#versionDePromptInexistente; PromptsTest#elCatalogoRechazaUnaVersionInexistente` | PASA |
| 15 | claude-extraction | Esquema de salida para la API | Solo palabras clave admitidas | `ClaudeOutputSchemaTest#soloPalabrasClaveAdmitidas` | PASA |
| 16 | claude-extraction | Esquema de salida para la API | Página sin mínimo | `ClaudeOutputSchemaTest#paginaSinMinimo` | PASA |
| 17 | claude-extraction | Esquema de salida para la API | Objetos cerrados | `ClaudeOutputSchemaTest#objetosCerrados` | PASA |
| 18 | claude-extraction | Esquema de salida para la API | Firma afirmativa conservada | `ClaudeOutputSchemaTest#firmaAfirmativaConservada` | PASA |
| 19 | claude-extraction | Esquema de salida para la API | Rutas alineadas con el esquema local | `ClaudeOutputSchemaTest#rutasAlineadasConElEsquemaLocal` | PASA |
| 20 | claude-extraction | Interpretación de una respuesta válida | Bloque de pensamiento ignorado | `ClaudeDocumentExtractorTest#bloqueDePensamientoIgnorado` | PASA |
| 21 | claude-extraction | Interpretación de una respuesta válida | Página cero en la respuesta | `ClaudeDocumentExtractorTest#paginaCeroEnLaRespuesta` | PASA |
| 22 | claude-extraction | Interpretación de una respuesta válida | Cita que no está en la página | `ClaudeDocumentExtractorTest#citaQueNoEstaEnLaPagina` | PASA |
| 23 | claude-extraction | Respuesta no utilizable | Texto que no es JSON | `ClaudeResponseFailureTest#textoQueNoEsJson` | PASA |
| 24 | claude-extraction | Respuesta no utilizable | JSON entre vallas de código | `ClaudeResponseFailureTest#jsonEntreVallasDeCodigo` | PASA |
| 25 | claude-extraction | Respuesta no utilizable | JSON que no cumple el esquema | `ClaudeResponseFailureTest#jsonQueNoCumpleElEsquema` | PASA |
| 26 | claude-extraction | Respuesta no utilizable | Firma false en la respuesta | `ClaudeResponseFailureTest#firmaFalseEnLaRespuesta` | PASA |
| 27 | claude-extraction | Respuesta no utilizable | Raíz que no es un objeto | `ClaudeResponseFailureTest#raizQueNoEsUnObjeto` | PASA |
| 28 | claude-extraction | Respuesta no utilizable | Sin bloques de contenido | `ClaudeResponseFailureTest#sinBloquesDeContenido` | PASA |
| 29 | claude-extraction | Respuesta no utilizable | Solo pensamiento o texto en blanco | `ClaudeResponseFailureTest#soloPensamientoOTextoEnBlanco` | PASA |
| 30 | claude-extraction | Respuesta no utilizable | Cuerpo HTTP ilegible | `ClaudeResponseFailureTest#cuerpoHttpIlegible` | PASA |
| 31 | claude-extraction | Motivo de parada distinto de end_turn | Salida truncada | `ClaudeResponseFailureTest#salidaTruncada` | PASA |
| 32 | claude-extraction | Motivo de parada distinto de end_turn | Rechazo con categoría | `ClaudeResponseFailureTest#rechazoConCategoria` | PASA |
| 33 | claude-extraction | Motivo de parada distinto de end_turn | Rechazo sin detalle | `ClaudeResponseFailureTest#rechazoSinDetalle` | PASA |
| 34 | claude-extraction | Motivo de parada distinto de end_turn | Otro motivo de parada | `ClaudeResponseFailureTest#otroMotivoDeParada` | PASA |
| 35 | claude-extraction | Errores HTTP y de red | Límite de peticiones persistente | `ClaudeHttpErrorTest#limiteDePeticionesPersistente` | PASA |
| 36 | claude-extraction | Errores HTTP y de red | Error de servidor recuperado por los reintentos | `ClaudeHttpErrorTest#errorDeServidorRecuperadoPorLosReintentos` | PASA |
| 37 | claude-extraction | Errores HTTP y de red | Error de servidor persistente | `ClaudeHttpErrorTest#errorDeServidorPersistente` | PASA |
| 38 | claude-extraction | Errores HTTP y de red | Clave rechazada | `ClaudeHttpErrorTest#claveRechazada` | PASA |
| 39 | claude-extraction | Errores HTTP y de red | Modelo inexistente | `ClaudeHttpErrorTest#modeloInexistente` | PASA |
| 40 | claude-extraction | Errores HTTP y de red | Petición inválida | `ClaudeHttpErrorTest#peticionInvalida` | PASA |
| 41 | claude-extraction | Errores HTTP y de red | Tiempo agotado | `ClaudeHttpErrorTest#tiempoAgotado` | PASA |
| 42 | claude-extraction | Errores HTTP y de red | Conexión rechazada | `ClaudeHttpErrorTest#conexionRechazada` | PASA |
| 43 | claude-extraction | Metadatos de cada extracción | Metadatos completos | `ClaudeDocumentExtractorTest#metadatosCompletos` | PASA |
| 44 | claude-extraction | Metadatos de cada extracción | Modelo exacto de la respuesta | `ClaudeDocumentExtractorTest#modeloExactoDeLaRespuesta` | PASA |
| 45 | claude-extraction | Metadatos de cada extracción | Modelo en blanco en la respuesta | `ClaudeDocumentExtractorTest#modeloEnBlancoEnLaRespuesta` | PASA |
| 46 | claude-extraction | Metadatos de cada extracción | Versión de prompt del albarán | `ClaudeDocumentExtractorTest#versionDePromptDelAlbaran` | PASA |
| 47 | claude-extraction | Coste estimado | Coste con Opus | `CostEstimatorTest#costeConOpus` | PASA |
| 48 | claude-extraction | Coste estimado | Coste con Haiku | `CostEstimatorTest#costeConHaiku` | PASA |
| 49 | claude-extraction | Coste estimado | Cero tokens | `CostEstimatorTest#ceroTokens` | PASA |
| 50 | claude-extraction | Coste estimado | Modelo sin precio | `ClaudeDocumentExtractorTest#modeloSinPrecio; CostEstimatorTest#modeloSinPrecioDaNull` | PASA |
| 51 | claude-extraction | Registro sin datos del documento | Extracción correcta sin datos en el log | `ClaudeDocumentExtractorTest#extraccionCorrectaSinDatosEnElLog` | PASA |
| 52 | claude-extraction | Clave API | Sin clave | `ClaudeDocumentExtractorTest#sinClave; ClaudeDocumentExtractorTest#sinClaveNoSeCreaElCliente` | PASA |
| 53 | claude-extraction | Clave API | Clave en blanco | `ClaudeDocumentExtractorTest#claveEnBlanco` | PASA |
| 54 | claude-extraction | Clave API | Sin clave y petición inválida | `ClaudeDocumentExtractorTest#sinClaveYPeticionInvalida` | PASA |
| 55 | claude-extraction | Clave API | Clave desde la variable de entorno | `ClaudeApiKeyFromEnvironmentTest#claveDesdeLaVariableDeEntorno` | PASA |
| 56 | claude-extraction | Clave API | Clave fuera de toString | `ClaudeConfigurationTest#claveFueraDeToStringDeLasPropiedadesDeSpring; ClaudePropertiesTest#claveFueraDeToString` | PASA |
| 57 | claude-extraction | Clave API | Clave fuera de logs y mensajes | `ClaudeHttpErrorTest#claveFueraDeLogsYMensajes` | PASA |
| 58 | claude-extraction | Configuración del adaptador | Valores por defecto | `ClaudeConfigurationTest#valoresPorDefecto` | PASA |
| 59 | claude-extraction | Configuración del adaptador | Valores por defecto sin Spring | `ClaudePropertiesTest#valoresPorDefectoSinSpring` | PASA |
| 60 | claude-extraction | Límites de la configuración | Valores límite válidos | `ClaudePropertiesTest#valoresLimiteValidos` | PASA |
| 61 | claude-extraction | Límites de la configuración | Valores no válidos | `ClaudePropertiesTest#laUriConCredencialesNoApareceEnElMensaje; ClaudePropertiesTest#valoresNoValidos` | PASA |
| 62 | claude-extraction | Límites de la configuración | Valor no válido con Spring | `ClaudeConfigurationTest#valorNoValidoConSpring` | PASA |
| 63 | claude-extraction | Precios configurados | Valores sobrescritos | `ClaudeConfigurationTest#valoresSobrescritos` | PASA |
| 64 | claude-extraction | Precios configurados | Modelo nuevo con un solo precio | `ClaudeConfigurationTest#modeloNuevoConUnSoloPrecio` | PASA |
| 65 | claude-extraction | Precios configurados | Modelo nuevo con los dos precios | `ClaudeConfigurationTest#modeloNuevoConLosDosPrecios` | PASA |
| 66 | claude-extraction | Tests del adaptador sin LLM real | Build por defecto sin la prueba real | `ClaudeTestSetupTest#elBuildPorDefectoExcluyeLaPruebaReal` | PASA |
| 67 | claude-extraction | Tests del adaptador sin LLM real | Perfil de OCR sin la prueba real | `ClaudeTestSetupTest#elPerfilOcrExcluyeLaPruebaReal` | PASA |
| 68 | claude-extraction | Tests del adaptador sin LLM real | Perfil llm sin clave | `ClaudeLiveSmokeTest#extraeLaFacturaConLaApiReal (solo -Pllm); ClaudeTestSetupTest#elPerfilLlmIncluyeLaPruebaRealYExcluyeLosTestsOcr` | PASA (+ ejecución -Pllm sin clave: saltado) |
| 69 | claude-extraction | Tests del adaptador sin LLM real | Prueba real con confirmación del usuario | `ClaudeLiveSmokeTest#extraeLaFacturaConLaApiReal (solo -Pllm)` | PASA (llamada real, -Pllm) |
| 70 | extraction-schema | Fallo del extractor | Catálogo de motivos | `ExtractionFailureTest#catalogoDeMotivos` | PASA |
| 71 | extraction-schema | Fallo del extractor | Motivo nulo o mensaje en blanco rechazados | `ExtractionFailureTest#motivoNuloOMensajeEnBlancoRechazados` | PASA |
| 72 | extraction-schema | Fallo del extractor | Metadatos opcionales del fallo | `ExtractionFailureTest#metadatosOpcionalesDelFallo` | PASA |
| 73 | extraction-schema | Fallo del extractor | Fallo propagado por el servicio | `ExtractionFailureTest#falloPropagadoPorElServicio` | PASA |
| 74 | extraction-schema | Fallo del extractor | Documento no soportado sin invocar al extractor que falla | `ExtractionFailureTest#documentoNoSoportadoSinInvocarAlExtractorQueFalla` | PASA |
| 75 | extraction-schema | Independencia del proveedor de LLM | Ninguna clase depende de un SDK de LLM | `ArchitectureTest#ningunaClaseFueraDelAdaptadorDeClaudeDependeDeUnSdkDeLlm` | PASA |
| 76 | extraction-schema | Independencia del proveedor de LLM | Jackson 2 solo en el adaptador | `ArchitectureTest#jackson2SoloEnElAdaptadorDeClaude` | PASA |
| 77 | extraction-schema | Independencia del proveedor de LLM | Los tests no llaman a un LLM real | `EndToEndWithoutLlmTest#facturaDe18150EsValida; EndToEndWithoutLlmTest#mismaFacturaConTotal18000NecesitaRevision` | PASA |

**Resumen:** 77/77 escenarios tienen test y pasan (claude-extraction 69/69, extraction-schema 8/8). Ningún escenario se queda sin test.

### Regresión de las specs vigentes (`openspec/specs/`, build `-Pocr`)

| Capability | Escenarios | Con test y pasando |
|------------|-----------|--------------------|
| document-classification | 14 | 14 |
| extraction-schema | 95 | 95 |
| field-validation | 62 | 62 |
| pdf-text-extraction | 61 | 61 (en el build por defecto, «Tesseract real reconoce una página escaneada» no se ejecuta, como corresponde: solo va con `-Pocr`) |

## 4. Tareas (`tasks.md`)

- Marcadas: 1.1, 1.2, 2.1, 2.2, 3.1 a 3.6, 4.1 a 4.4, 5.1, 6.1 y 6.3.
- **Sin marcar: 6.2.** Lo que pedía ya se cumple: `ClaudeLiveSmokeTest` existe con `@Tag("llm")` y aborta con `TestAbortedException` nombrando `ANTHROPIC_API_KEY`, y el escenario «Perfil llm sin clave» se ha verificado (comando 3). La verificación se hizo con `-Dtest=ClaudeLiveSmokeTest` en vez de `-Dgroups=llm`, pero el efecto es el mismo: solo esa clase. QA no marca la casilla: tiene que marcarla quien corresponda antes de archivar. La prueba con clave también se ha hecho, con autorización explícita del usuario en esta sesión (comando 4).

## 5. Higiene

- `git status` no muestra `.env`, y `git check-ignore .env` confirma que está ignorado.
- `grep 'sk-ant-[A-Za-z0-9]'` sobre los ficheros versionados y los no versionados no ignorados encuentra 10 ficheros (8 de test, `spec.md` y `tasks.md`). Todas las coincidencias son la clave falsa `sk-ant-test-0000`, salvo una: la variante falsa `sk-ant-tést-0000` en `ClaudePropertiesTest.java:145`, que es un caso de prueba de caracteres no ASCII. No aparece ninguna clave real.
- No hay ficheros `.pdf`, ni en git ni en el árbol de trabajo fuera de `target/`.
- No se ha aplicado evaluación con dataset: el cambio añade el adaptador, pero el dataset etiquetado y la evaluación de modelos no forman parte de su alcance. La única métrica de LLM es la de la prueba real (sección 2).
