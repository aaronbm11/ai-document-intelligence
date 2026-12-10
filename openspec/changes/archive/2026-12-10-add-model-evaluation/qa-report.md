# Informe de QA: add-model-evaluation

- **Rama:** `change/add-model-evaluation`, HEAD `1c92116`
- **Fecha:** 2026-12-10
- **Responsable:** qa-evaluator (paso 6 de CLAUDE.md)
- **Alcance:** verificación sin gasto. La evaluación real (tareas 9.1 a 9.4) **no** se ha ejecutado: la lanza la sesión
  principal con el visto bueno del usuario. Todas las órdenes se han ejecutado con `env -u ANTHROPIC_API_KEY`
  (comprobado antes: `env | grep -c ANTHROPIC` = `0`). No se ha leído `.env` ni se han tocado los contenedores
  `proyectollm-*`, su volumen ni el puerto 8080.

## Veredicto: **LISTO**

## 1. Build y tests

| Orden (desde `backend/`) | Resultado |
|---|---|
| `env -u ANTHROPIC_API_KEY ./mvnw -o verify` | `BUILD SUCCESS` (40,6 s). `Tests run: 1134, Failures: 0, Errors: 0, Skipped: 0` |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -Pocr verify` | `BUILD SUCCESS` (43,4 s). `Tests run: 1136, Failures: 0, Errors: 0, Skipped: 0` (+2: `DatasetOcrTest` y `TesseractRealOcrTest`) |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -q package -DskipTests` | código 0 |

`git status --short --untracked-files=all` vacío antes y después de los dos `verify`, del `package` y de todas las órdenes
de la evaluación.

## 2. Escenarios que verifica qa-evaluator con órdenes

| Escenario | Comprobación | Resultado |
|---|---|---|
| `model-evaluation` / Lanzamiento manual / **El jar de la demo no cambia de clase principal** | `./mvnw -o package -DskipTests` en verde; `MANIFEST.MF` de `target/backend-0.0.1-SNAPSHOT.jar`: `Main-Class: org.springframework.boot.loader.launch.JarLauncher`, `Start-Class: com.docintel.BackendApplication`. `docker build -t qa-add-model-evaluation:check backend/` → código 0; el `/app/app.jar` de la imagen (extraído con `docker create` + `docker cp`) tiene el mismo `Start-Class: com.docintel.BackendApplication`. Imagen y contenedor borrados después (`docker rmi`), sin `prune` | Pasa |
| `model-evaluation` / Tests de la evaluación sin LLM real / **Build por defecto sin gasto** | `env -u ANTHROPIC_API_KEY ./mvnw -o verify` en verde; `docs/evaluacion/` no existe y `evaluation/dataset/` sin cambios (`git status` vacío) | Pasa |
| `evaluation-dataset` / Escritura del dataset / **El build por defecto no escribe el dataset** | `DatasetWriteTest` (único `@Tag("dataset")`) no aparece en el log de `verify` ni de `-Pocr verify` ni en `target/surefire-reports`; `git status` vacío. Además lo cita `DatasetSetupTest` | Pasa |
| `evaluation-dataset` / Texto de los PDF del dataset / **Escaneados legibles por el OCR** | `DatasetOcrTest` con `-Pocr`: `Tests run: 1, Failures: 0` | Pasa |

## 3. Plan real (9.1) sin clave, por el lanzador

`env -u ANTHROPIC_API_KEY ./mvnw -o -q -Peval spring-boot:run -Dspring-boot.run.arguments="<args>"`. En ninguna se ha creado
`docs/evaluacion/` ni ha cambiado el árbol de trabajo.

| Argumentos | Salida relevante (literal) | Código |
|---|---|---|
| `--run=qa-plan --phase=pilot` | `Plan de la fase pilot (no se ha llamado al LLM ni escrito nada)`; haiku `2 documentos pendientes, esperado 0.0021 USD, peor caso 0.0337 USD`; sonnet `esperado 0.0349 USD, peor caso 0.3541 USD`; opus `esperado 0.0695 USD, peor caso 0.6913 USD`; `Total: esperado 0.1066 USD, peor caso 1.0791 USD`; `Gasto acumulado de todas las ejecuciones: 0 USD; tope: 4.00 USD`; `Clave del proveedor: no configurada (exporta ANTHROPIC_API_KEY en la shell de la orden)`; `Escaneados: todos con OCR`; `Estado: PLANNED (código de salida 0)` | 0 |
| `--run=qa-plan --phase=pilot --confirm-spend` | `Rechazado: La clave del proveedor no está configurada: exporta ANTHROPIC_API_KEY en la shell de la orden` / `Estado: REFUSED (código de salida 2)` | 2 |
| `--run=qa-plan --phase=full` | Plan de 26 documentos por modelo; `Total: esperado 1.4449 USD, peor caso 14.0401 USD`; `Estado: PLANNED (código de salida 0)` | 0 |
| `--run=qa-plan --phase=full --confirm-spend` | `Rechazado: La clave del proveedor no está configurada: ...` / `Estado: REFUSED (código de salida 2)` | 2 |
| `--run=qa-plan --phase=report` (sin datos) | `Rechazado: No existe la ejecución qa-plan en la carpeta de salida` / `Estado: REFUSED (código de salida 2)` | 2 |
| `--run=../x --phase=pilot` | `Argumento no válido --run: debe cumplir ^[a-z0-9][a-z0-9-]{0,63}$` | 2 |
| `--phase=pilot` | `Argumento no válido --run: es obligatorio` | 2 |

Nota: sin clave, `--phase=full --confirm-spend` se niega por la clave, que en `EvaluationRunner` se comprueba antes que la
piloto. El rechazo por «piloto no terminada» (`La piloto de la ejecución ... no está terminada`) no se puede alcanzar por el
lanzador sin clave; lo cubren `EvaluationRunnerChecksTest` («Pasada completa sin piloto terminada», «Piloto con un fallo
definitivo»), en verde. No se ha usado una clave, ni siquiera ficticia, contra el lanzador.

## 4. Reproducibilidad del dataset

`DatasetV1Test.datasetDelRepositorioAlDia` (escenario «Dataset del repositorio al día») regenera el dataset en una carpeta
temporal y compara `manifest.json` sin `sha256`, las 26 etiquetas y el texto por página de los PDF no escaneados con
`evaluation/dataset/v1/`: pasa en los dos `verify`. `DatasetGeneratorTest` («Dos generaciones idénticas», «Metadatos fijos del
PDF») también pasa. No se ha ejecutado `-Pdataset` para no escribir en el repositorio.

## 5. OpenSpec y tareas

- `bash -ilc 'openspec validate add-model-evaluation --strict'` → `Change 'add-model-evaluation' is valid`.
- Tareas 1.1 a 8.3: 17/17 marcadas. Sin marcar: 9.1, 9.2, 9.3 y 9.4 (ejecuciones reales, fuera de este paso por diseño).

## 6. La demo sigue intacta

- `BackendApplicationTests`: `Tests run: 2, Failures: 0` (`contextLoads` y `laDemoNoCargaLaEvaluacion`, que comprueba que no
  hay beans de tipo `com.docintel.evaluation.*` en el contexto de la demo).
- Las tres clases con beans de evaluación (`EvaluationApplication`, `EvaluationConfiguration`, `EvaluationCommandRunner`)
  llevan `@Profile("evaluation")`; `BackendApplication` sin cambios.
- `Start-Class` del jar y de la imagen Docker: `com.docintel.BackendApplication` (sección 2).
- `application-evaluation.properties` solo contiene `max-retries=0` y `timeout=600s`.

## 7. Revisión manual de seguridad

- `git grep` de patrones de secretos (`sk-ant-...`, claves privadas, `password=` literal, `api_key=` literal) en `HEAD`: solo
  claves ficticias de test (`sk-ant-test-0000`, `sk-ant-ficticia-0000`, `sk-ant-falsa-e2e`) y contraseñas tomadas de
  Testcontainers. Ningún secreto real. `.env` no está versionado (`.gitignore:1:.env`).
- Ficheros nuevos de este cambio (backend, dataset, README, bitácora): sin claves ni rutas absolutas en el código de producción;
  el README usa `ANTHROPIC_API_KEY=...` como marcador.
- README, sección «Evaluación de modelos»: órdenes correctas y coherentes con el lanzador (plan, piloto, pasada completa,
  informe), regeneración del dataset, tope global (4 USD, máximo 4,50, coincide con `EvaluationCommand.MAX_MAX_USD`), aviso de
  coste («gasta dinero»), aviso de Ctrl+C, códigos de salida y coste esperado (0,11 USD piloto y 1,5 USD completa, coherentes
  con el plan observado: 0,1066 y 1,4449 USD). «4 de ellos escaneados» coincide con el dataset.

### Observaciones menores (no bloquean)

1. El README dice «los bytes son deterministas» al regenerar el dataset; la spec («Dataset del repositorio al día») advierte
   que los bytes y el SHA-256 de los PDF pueden cambiar con la versión de Java o de zlib. Convendría matizarlo («deterministas
   con la misma versión de Java y PDFBox»).
2. «2,3 USD con un 50 % de margen» sale de redondear 1,5 × 1,5; con el plan real (1,4449 USD) serían unos 2,2 USD. Cosmético.
3. El plan de `--phase=full` sin piloto no avisa de que la piloto falta (la spec no lo exige; la negativa llega con
   `--confirm-spend`).
4. Docker deja caché de build de la imagen de prueba; no se ha hecho `prune` por la regla de no limpiar de forma general.

## 8. Matriz de trazabilidad

**Cobertura: 117/117 escenarios verificados** — 115 con al menos un test que los cita (`Scenario: <nombre>`) y 2 que la spec
asigna a qa-evaluator y se han verificado con órdenes (sección 2). Por capacidad: `claude-extraction` 7, `document-pipeline`
2, `evaluation-dataset` 23, `extraction-schema` 5, `model-evaluation` 80. Todos los tests citados pasan (0 fallos en los dos
`verify`; `DatasetOcrTest` solo corre con `-Pocr`).

| Capacidad | Requisito | Escenario | Test(s) | Estado |
|---|---|---|---|---|
| claude-extraction | Fábrica de extractores de Claude por modelo | El mismo effort explícito para los tres modelos | ClaudeDocumentExtractorFactoryTest.java  | Pasa |
| claude-extraction | Fábrica de extractores de Claude por modelo | Effort configurado distinto | ClaudeDocumentExtractorFactoryTest.java  | Pasa |
| claude-extraction | Fábrica de extractores de Claude por modelo | Modelo con formato no válido | ClaudeDocumentExtractorFactoryTest.java  | Pasa |
| claude-extraction | Fábrica de extractores de Claude por modelo | Fábrica sin clave | ClaudeDocumentExtractorFactoryTest.java  | Pasa |
| claude-extraction | Instancias y cierre de la fábrica de Claude | Misma instancia por modelo y cierre | ClaudeDocumentExtractorFactoryTest.java  | Pasa |
| claude-extraction | Instancias y cierre de la fábrica de Claude | Bean de la fábrica | ClaudeConfigurationTest.java  | Pasa |
| claude-extraction | Ajustes y precios de la fábrica de Claude | Ajustes y precios | ClaudeDocumentExtractorFactoryTest.java  | Pasa |
| document-pipeline | Independencia del módulo document | Reglas de arquitectura de document | ArchitectureTest.java  | Pasa |
| document-pipeline | Independencia del módulo document | La evaluación usa el pipeline sin tocar la persistencia | ArchitectureTest.java  | Pasa |
| evaluation-dataset | Ubicación y manifiesto del dataset | Manifiesto del dataset v1 | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Ubicación y manifiesto del dataset | PDF modificado | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Ubicación y manifiesto del dataset | Etiqueta que falta | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Contenido de la etiqueta | Etiqueta de factura cargada | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Contenido de la etiqueta | Etiqueta de error sembrado | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Contenido de la etiqueta | Clave desconocida | LabelFormatTest.java  | Pasa |
| evaluation-dataset | Valores de la etiqueta | Dirección en dos líneas | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Valores de la etiqueta | Importe como número JSON | LabelFormatTest.java  | Pasa |
| evaluation-dataset | Coherencia interna de la etiqueta | No soportado con extracción | LabelFormatTest.java  | Pasa |
| evaluation-dataset | Coherencia interna de la etiqueta | Decisión incoherente con los hallazgos | LabelFormatTest.java  | Pasa |
| evaluation-dataset | Generador determinista | Dos generaciones idénticas | DatasetGeneratorTest.java  | Pasa |
| evaluation-dataset | Generador determinista | Metadatos fijos del PDF | DatasetGeneratorTest.java  | Pasa |
| evaluation-dataset | Generador determinista | Dataset del repositorio al día | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Escritura del dataset | El build por defecto no escribe el dataset | DatasetSetupTest.java  | Pasa |
| evaluation-dataset | Composición del dataset v1 | Recuentos del dataset | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Composición del dataset v1 | Variedad de facturas y albaranes | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Composición del dataset v1 | Errores sembrados | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Solo datos inventados | Partes del catálogo inventado | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Verdad de referencia coherente | Factura válida coherente | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Verdad de referencia coherente | Error sembrado detectado | DatasetV1Test.java EvaluationMetricsTest.java  | Pasa |
| evaluation-dataset | Verdad de referencia coherente | Todos los documentos coherentes | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Texto de los PDF del dataset | Nativos y escaneados sin OCR | DatasetV1Test.java  | Pasa |
| evaluation-dataset | Texto de los PDF del dataset | Escaneados legibles por el OCR | DatasetOcrTest.java  | Pasa |
| extraction-schema | Fábrica de extractores por modelo | La fábrica no depende del proveedor | ArchitectureTest.java  | Pasa |
| extraction-schema | Ajustes y precios de la fábrica | Componentes de los records | ExtractorSettingsTest.java  | Pasa |
| extraction-schema | Ajustes y precios de la fábrica | Precio negativo o ausente rechazado | ExtractorSettingsTest.java  | Pasa |
| extraction-schema | Ajustes y precios de la fábrica | Precio cero admitido | ExtractorSettingsTest.java  | Pasa |
| extraction-schema | Ajustes y precios de la fábrica | Ajustes no válidos rechazados | ExtractorSettingsTest.java  | Pasa |
| model-evaluation | Lanzamiento manual | Perfil de Maven de la evaluación | EvaluationLauncherSetupTest.java  | Pasa |
| model-evaluation | Lanzamiento manual | El jar de la demo no cambia de clase principal | (verificación manual de qa-evaluator, ver sección 2) | Pasa (orden) |
| model-evaluation | Contexto aislado de la demo | Contexto de la evaluación sin base de datos ni servidor web | EvaluationApplicationTest.java  | Pasa |
| model-evaluation | Contexto aislado de la demo | La demo no carga la evaluación | BackendApplicationTests.java EvaluationLauncherSetupTest.java  | Pasa |
| model-evaluation | Llamadas sin reintentos en la evaluación | Reintentos desactivados y tiempo máximo en la evaluación | EvaluationApplicationTest.java  | Pasa |
| model-evaluation | Llamadas sin reintentos en la evaluación | Reintentos del SDK activados | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Argumentos de la orden | Valores por defecto | ProcessingConfigurationTest.java DocumentConfigurationTest.java EvaluationCommandTest.java ClaudeClassificationPropertiesTest.java ClaudeConfigurationTest.java ClaudeClassificationConfigurationTest.java ClaudePropertiesTest.java  | Pasa |
| model-evaluation | Argumentos de la orden | Valores límite del tope | EvaluationCommandTest.java  | Pasa |
| model-evaluation | Argumentos rechazados | Argumentos no válidos | ProcessingModelTest.java EvaluationCommandTest.java  | Pasa |
| model-evaluation | Plan sin confirmación | Plan de la piloto | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Plan sin confirmación | Plan sin clave | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Comprobaciones antes de gastar | Sin clave | NoApiKeyTest.java EvaluationRunnerChecksTest.java EvaluationApplicationTest.java ClaudeDocumentExtractorTest.java ClaudeDocumentClassifierTest.java  | Pasa |
| model-evaluation | Comprobaciones antes de gastar | Modelo sin precio | EvaluationRunnerChecksTest.java CostEstimatorTest.java ClaudeDocumentExtractorTest.java  | Pasa |
| model-evaluation | Comprobaciones antes de gastar | Escaneado sin OCR | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Estado previo coherente | Pasada completa sin piloto terminada | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Estado previo coherente | Piloto con un fallo definitivo | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Estado previo coherente | Huella distinta al reanudar | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Estado previo coherente | Línea dañada en otra ejecución | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Pipeline real con un extractor por modelo | Piloto completa | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Pipeline real con un extractor por modelo | Pasada completa tras la piloto | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Ajustes iguales para los tres modelos | Huella de la ejecución | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Coste esperado de referencia | Esperado de una factura con Sonnet | CostEstimateTest.java  | Pasa |
| model-evaluation | Coste esperado de referencia | Esperado de un no soportado | CostEstimateTest.java  | Pasa |
| model-evaluation | Coste esperado de referencia | Texto largo en la clasificación | CostEstimateTest.java  | Pasa |
| model-evaluation | Coste esperado calibrado | Esperado calibrado | CostEstimateTest.java  | Pasa |
| model-evaluation | Coste en el peor caso | Peor caso con Opus | CostEstimateTest.java  | Pasa |
| model-evaluation | Tope de gasto acumulado | Tope superado por el siguiente documento | EvaluationRunnerTest.java CostEstimateTest.java  | Pasa |
| model-evaluation | Tope de gasto acumulado | Tope alcanzado justo | CostEstimateTest.java  | Pasa |
| model-evaluation | Tope de gasto acumulado | Parada por el tope en la piloto | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Tope de gasto acumulado | Gasto de otras ejecuciones | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Coste imputado a llamadas sin metadatos | Tiempo agotado sin metadatos con el peor caso imputado | EvaluationRunnerTest.java AttemptLogTest.java  | Pasa |
| model-evaluation | Coste imputado a llamadas sin metadatos | Respuesta ilegible sin metadatos con el peor caso imputado | AttemptLogTest.java  | Pasa |
| model-evaluation | Coste imputado a llamadas sin metadatos | Límite de peticiones sin coste imputado | AttemptLogTest.java  | Pasa |
| model-evaluation | Piloto y proyección de la pasada completa | Proyección tras la piloto | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Registro de intentos y reanudación | Reanudación tras un corte | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Registro de intentos y reanudación | Última línea cortada | AttemptLogTest.java  | Pasa |
| model-evaluation | Registro de intentos y reanudación | Línea dañada en medio | EvaluationRunnerChecksTest.java  | Pasa |
| model-evaluation | Fallos que dependen del modelo | Respuesta no válida de un modelo | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Fallos que paran la ejecución | Credenciales rechazadas | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Fallos que paran la ejecución | Rechazo de la petición al clasificar | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Fallos que paran la ejecución | Rechazo de la petición al extraer en la piloto | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Fallos que paran la ejecución | Rechazo de la petición al extraer en la pasada completa | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Registro ante errores inesperados | Excepción inesperada durante un par | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Resultados sin datos sensibles | Sin clave ni rutas absolutas | EvaluationApplicationTest.java  | Pasa |
| model-evaluation | Resultados sin datos sensibles | El mensaje del fallo no se guarda | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Contenido de cada intento | Intento guardado completo | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Resultado de la comparación de un campo | Ausencias | FieldComparisonTest.java  | Pasa |
| model-evaluation | Resultado de la comparación de un campo | Sin extracción del tipo esperado | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación por clase de campo | Importes con distinta escala | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación por clase de campo | Importe distinto | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación por clase de campo | Identificadores fiscales normalizados | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación por clase de campo | Fechas | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación por clase de campo | Moneda y firma | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación de textos | Textos con espacios y mayúsculas | FieldComparisonTest.java  | Pasa |
| model-evaluation | Reglas de comparación de textos | Direcciones con coma o salto de línea | FieldComparisonTest.java  | Pasa |
| model-evaluation | Campos de cabecera evaluados | Campos de una factura y de un albarán | FieldComparisonTest.java  | Pasa |
| model-evaluation | Acierto por campo | Acierto con un fallo de cada clase | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acierto de líneas y del desglose de IVA | Línea distinta y línea de más | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acierto de líneas y del desglose de IVA | Desglose de IVA correcto | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acierto de la clasificación | Ambigua y fallida cuentan como error | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acierto de la clasificación | Fallo al extraer con la clasificación correcta | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Citas sin respaldo | Dos citas sin respaldo | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Citas sin respaldo | Sin extracciones | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Citas sin respaldo | Retención contada una vez | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acuerdo con la decisión esperada y errores sembrados | Acuerdo con un desacuerdo y un fallo | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acuerdo con la decisión esperada y errores sembrados | Ambigua frente a revisión esperada | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Acuerdo con la decisión esperada y errores sembrados | Error sembrado detectado | DatasetV1Test.java EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Latencia y tokens | Media y p90 | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Latencia y tokens | Media con redondeo y un solo valor | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Latencia y tokens | Latencia y tokens del conjunto común de extracción | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Coste por modelo | Coste total y por documento | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Conjunto común de comparación | Un modelo con un documento menos | ReportWriterTest.java  | Pasa |
| model-evaluation | Conjunto común de comparación | Documento mal clasificado solo por un modelo | EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Informe en Markdown y JSON | Informe de la piloto con extracciones perfectas | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Informe en Markdown y JSON | Recalcular el informe sin gastar | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Informe en Markdown y JSON | Informe de una ejecución inexistente | EvaluationRunnerTest.java  | Pasa |
| model-evaluation | Conclusión automática | Conclusión entre modelos cercanos | EvaluationRunnerTest.java EvaluationMetricsTest.java  | Pasa |
| model-evaluation | Independencia del módulo evaluation | Reglas de arquitectura de evaluation | ArchitectureTest.java  | Pasa |
| model-evaluation | Tests de la evaluación sin LLM real | Build por defecto sin gasto | (verificación manual de qa-evaluator, ver sección 2) | Pasa (orden) |
| model-evaluation | Tests de la evaluación sin LLM real | Base-url que no es de bucle local | EvaluationApplicationTest.java  | Pasa |
