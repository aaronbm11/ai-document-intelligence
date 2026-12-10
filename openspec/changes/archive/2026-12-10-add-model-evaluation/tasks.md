# Tareas: add-model-evaluation

## Reglas comunes

- **Sin LLM real en los tests.** Ningún test ni script llama a la API de Anthropic: se usan dobles del clasificador y de la
  fábrica, o el servidor HTTP falso local (`FakeAnthropicApi`). Las únicas llamadas reales son las de las tareas 9.2 y 9.3, y
  solo con el visto bueno explícito del usuario para cada una.
- **La demo no se toca.** No parar, modificar ni leer los contenedores `proyectollm-*`, su volumen, el puerto 8080 ni `.env`.
- **Maven**, desde `backend/`: `env -u ANTHROPIC_API_KEY ./mvnw verify`, con Docker en marcha (Testcontainers).
- **Trazabilidad.** Cada test cita `// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`.
- **Sin dependencias nuevas.** PDFBox, Jackson 3, JUnit 5, AssertJ y ArchUnit ya están en el `pom.xml`.
- Los números de decisión remiten a `design.md`. «(todos)» son todos los escenarios del requisito.
- Cada bloque termina con `./mvnw verify` en verde.

## 1. Puerto de la fábrica de extractores

- [x] 1.1 `DocumentExtractorFactory`, `ExtractorSettings` y `TokenPrice` en `com.docintel.extraction` (decisión 4), con sus
  validaciones, y la comprobación de arquitectura de la fábrica en `ArchitectureTest`.
  - Escenarios: `extraction-schema` / «Fábrica de extractores por modelo» y «Ajustes y precios de la fábrica» (todos).
- [x] 1.2 `ClaudeDocumentExtractorFactory` en `com.docintel.extraction.adapter.claude` y su bean en `ClaudeConfiguration`
  (con `destroyMethod = "close"`). Tests con el servidor HTTP falso.
  - Escenarios: `claude-extraction` / «Fábrica de extractores de Claude por modelo», «Instancias y cierre de la fábrica de
    Claude» y «Ajustes y precios de la fábrica de Claude» (todos).

## 2. Reglas de arquitectura

- [x] 2.1 `ArchitectureTest`: la regla «ningún módulo depende de document» pasa a excluir `evaluation`, que solo puede usar el
  paquete raíz de `document` (decisión 3); el núcleo de `document` no depende de `evaluation`; y las reglas nuevas de
  `evaluation`. La prueba de la regla con clases de ejemplo usa clases de test importadas solo en ese test.
  - Escenarios:
    - `document-pipeline` / «Independencia del módulo document» (todos);
    - `model-evaluation` / «Independencia del módulo evaluation» / «Reglas de arquitectura de evaluation».

## 3. Formato de las etiquetas

- [x] 3.1 En `com.docintel.evaluation`: `DatasetManifest`, `DatasetDocument` (etiqueta con la `extraction` cargada como
  `InvoiceExtraction` o `DeliveryNoteExtraction`), `ExpectedFinding` y `DatasetReader`, con Jackson 3, comprobación del
  SHA-256 y validación de las etiquetas. Tests con etiquetas pequeñas escritas a mano en `src/test/resources/evaluation/`.
  - Escenarios:
    - `evaluation-dataset` / «Contenido de la etiqueta» / «Clave desconocida»;
    - `evaluation-dataset` / «Valores de la etiqueta» / «Importe como número JSON»;
    - `evaluation-dataset` / «Coherencia interna de la etiqueta» (todos).

## 4. Generador y dataset v1

- [x] 4.1 Generador en `backend/src/test/java/com/docintel/evaluation/dataset/` (decisiones 1 y 2): catálogo de datos
  inventados, las tres maquetaciones, las direcciones en dos líneas, el cálculo de NIF/CIF con control, los errores sembrados, los escaneados y los metadatos
  fijos. Test de escritura con la etiqueta `dataset` y perfil de Maven `dataset`; `excludedGroups` pasa a `ocr,llm,dataset` por
  defecto, a `llm,dataset` en el perfil `ocr` y a `ocr,dataset` en el perfil `llm`.
  - Escenarios: `evaluation-dataset` / «Generador determinista» / «Dos generaciones idénticas» y «Metadatos fijos del PDF».
- [x] 4.2 Generar `evaluation/dataset/v1/` con `./mvnw -Pdataset -Dgroups=dataset test` y añadir los tests sobre el dataset del
  repositorio (leído desde `../evaluation/dataset/v1`). El test de OCR real lleva la etiqueta `ocr`.
  - Escenarios:
    - `evaluation-dataset` / «Ubicación y manifiesto del dataset» (todos);
    - `evaluation-dataset` / «Contenido de la etiqueta» / «Etiqueta de factura cargada» y «Etiqueta de error sembrado»;
    - `evaluation-dataset` / «Valores de la etiqueta» / «Dirección en dos líneas»;
    - `evaluation-dataset` / «Generador determinista» / «Dataset del repositorio al día»;
    - `evaluation-dataset` / «Composición del dataset v1», «Solo datos inventados», «Verdad de referencia coherente» y
      «Texto de los PDF del dataset» (todos; «Escaneados legibles por el OCR» se ejecuta con `-Pocr`).

## 5. Intentos, huella y comparación

- [x] 5.1 `Attempt` (con su conversión desde `PipelineResult` y a una línea JSON, con el coste imputado y el tipo de extracción, sin el
  mensaje de los fallos ni rutas), `AttemptLog` (añadir con `flush` y `force`, leer tolerando una última línea cortada y rechazando una dañada
  en medio), el gasto acumulado de todos los `<out>/*/attempts.jsonl` y `RunFingerprint` (`run.json`) (decisión 8).
  - Escenarios: `model-evaluation` / «Registro de intentos y reanudación» / «Última línea cortada».
- [x] 5.2 `FieldComparison` y sus resultados (`CORRECTO`, `OMITIDO`, `INVENTADO`, `DISTINTO`, `SIN_EXTRACCION`) (decisión 9).
  - Escenarios: `model-evaluation` / «Resultado de la comparación de un campo», «Reglas de comparación por clase de campo» y
    «Reglas de comparación de textos» (todos).

## 6. Métricas, coste e informe

- [x] 6.1 Métricas por modelo a partir de las etiquetas y los intentos definitivos, sobre el conjunto común y el conjunto común
  de extracción (decisión 10); un `Failed` en `EXTRACTION` cuenta como bien clasificado si su tipo de extracción es el
  esperado.
  - Escenarios:
    - `model-evaluation` / «Campos de cabecera evaluados», «Acierto por campo», «Acierto de líneas y del desglose de IVA»,
      «Citas sin respaldo», «Acuerdo con la decisión esperada y errores sembrados», «Latencia y tokens», «Coste por modelo» y
      «Conjunto común de comparación» (todos);
    - `model-evaluation` / «Acierto de la clasificación» / «Ambigua y fallida cuentan como error».
- [x] 6.2 `CostEstimate` (esperado de referencia, calibrado, peor caso y su parte de clasificación o de extracción para el coste
  imputado) y la comprobación del tope (decisión 7).
  - Escenarios:
    - `model-evaluation` / «Coste esperado de referencia», «Coste esperado calibrado», «Coste en el peor caso» y «Coste imputado
      a llamadas sin metadatos» (todos);
    - `model-evaluation` / «Tope de gasto acumulado» / «Tope superado por el siguiente documento» y «Tope alcanzado justo».
- [x] 6.3 `ReportWriter`: `report.json` y `report.md` con la configuración, la tabla comparativa, la tabla de campos fallados,
  el detalle de fallos, las notas y la conclusión automática.
  - Escenarios: `model-evaluation` / «Conclusión automática» (todos).

## 7. Ejecutor

- [x] 7.1 `EvaluationCommand` (argumentos).
  - Escenarios: `model-evaluation` / «Argumentos de la orden» y «Argumentos rechazados» (todos).
- [x] 7.2 `EvaluationRunner`, sin Spring: carga del dataset, procesado previo con `PdfTextExtractor`, plan y comprobaciones
  antes de gastar (decisiones 6 y 7). Tests con «el ejecutor de prueba» y «el dataset de prueba» (copia de `inv-02`, `dn-01` y
  `uns-01` del dataset del repositorio).
  - Escenarios:
    - `model-evaluation` / «Plan sin confirmación» y «Comprobaciones antes de gastar» (todos);
    - `model-evaluation` / «Llamadas sin reintentos en la evaluación» / «Reintentos del SDK activados»;
    - `model-evaluation` / «Estado previo coherente» / «Pasada completa sin piloto terminada», «Piloto con un fallo
      definitivo» y «Línea dañada en otra ejecución» (las carpetas se preparan con `AttemptLog`);
    - `model-evaluation` / «Registro de intentos y reanudación» / «Línea dañada en medio».
- [x] 7.3 Bucle de `EvaluationRunner`: `DocumentPipeline` por modelo, orden documento a documento, tope, registro tras cada par,
  reanudación, el `ProgressListener` que guarda el tipo de extracción, tratamiento de los fallos con el coste imputado, el registro en un `finally`, proyección tras la piloto, escritura
  de `run.json` y regeneración del informe al terminar; fase `report`.
  - Escenarios:
    - `model-evaluation` / «Pipeline real con un extractor por modelo», «Ajustes iguales para los tres modelos», «Piloto y
      proyección de la pasada completa», «Fallos que dependen del modelo», «Fallos que paran la ejecución», «Registro ante
      errores inesperados», «Contenido de cada intento» e «Informe en Markdown y JSON» (todos);
    - `model-evaluation` / «Estado previo coherente» / «Huella distinta al reanudar»;
    - `model-evaluation` / «Tope de gasto acumulado» / «Parada por el tope en la piloto» y «Gasto de otras ejecuciones»;
    - `model-evaluation` / «Acierto de la clasificación» / «Fallo al extraer con la clasificación correcta»;
    - `model-evaluation` / «Registro de intentos y reanudación» / «Reanudación tras un corte»;
    - `model-evaluation` / «Resultados sin datos sensibles» / «El mensaje del fallo no se guarda».

## 8. Lanzador y documentación

- [x] 8.1 `com.docintel.evaluation.app`: `EvaluationApplication` sin autoconfiguración, con `WebApplicationType.NONE`, el
  perfil `evaluation` y el escaneo de la decisión 5; `application-evaluation.properties` con `max-retries=0` y `timeout=600s`;
  el bean del ejecutor; un `ApplicationRunner` que traduce el estado a los códigos de salida (0, 2, 3, 4 y 5);
  `@Profile("evaluation")` en todas sus clases; la propiedad `start-class` del `pom.xml` y el perfil de Maven `eval` que la
  cambia (decisión 5). El soporte de sus tests comprueba que `base-url` es de bucle local antes de arrancar.
  - Escenarios con test:
    - `model-evaluation` / «Lanzamiento manual» / «Perfil de Maven de la evaluación»;
    - `model-evaluation` / «Contexto aislado de la demo» (todos);
    - `model-evaluation` / «Llamadas sin reintentos en la evaluación» / «Reintentos desactivados y tiempo máximo en la
      evaluación»;
    - `model-evaluation` / «Resultados sin datos sensibles» / «Sin clave ni rutas absolutas»;
    - `model-evaluation` / «Tests de la evaluación sin LLM real» / «Base-url que no es de bucle local».
  - Escenario que se comprueba con una orden y verifica `qa-evaluator`: `model-evaluation` / «Lanzamiento manual» / «El jar
    de la demo no cambia de clase principal».
- [x] 8.2 README (sección «Evaluación de modelos»: qué mide, cómo regenerar el dataset, las órdenes de plan, piloto, pasada
  completa e informe, el tope global y el coste esperado) y entrada en `docs/bitacora.md`.
- [x] 8.3 Verificación sin gasto: `env -u ANTHROPIC_API_KEY ./mvnw -o verify` y `./mvnw -Pocr verify` en verde.
  - Escenarios que se comprueban con órdenes y verifica `qa-evaluator`:
    - `model-evaluation` / «Tests de la evaluación sin LLM real» / «Build por defecto sin gasto»;
    - `evaluation-dataset` / «Escritura del dataset» / «El build por defecto no escribe el dataset»;
    - `evaluation-dataset` / «Texto de los PDF del dataset» / «Escaneados legibles por el OCR» (con `-Pocr`).

## 9. Ejecuciones reales (cuestan dinero)

Cada tarea de este bloque se para y espera el visto bueno explícito del usuario antes de ejecutarse. El id de la ejecución es
la fecha del día de la piloto (por ejemplo `2026-12-10`) y se usa el mismo en 9.1, 9.2, 9.3 y 9.4, salvo que haya que
repetir la piloto (9.2). El tope cuenta lo gastado en todas las carpetas de `docs/evaluacion/`. La clave se exporta solo en
la shell de la orden, nunca se escribe en ficheros.

- [x] 9.1 Plan real, gratis: `./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=<id> --phase=pilot"`. Enseñar
  al usuario el plan (coste esperado y peor caso por modelo, OCR de los escaneados) y pedirle el visto bueno para la piloto.
- [x] 9.2 **Piloto (solo con el visto bueno explícito del usuario).** La misma orden con `--confirm-spend`. Enseñar al usuario
  el gasto real por modelo y la proyección de la pasada completa, y parar. Si termina con `ABORTED` o algún par no queda
  `COMPLETED` (por ejemplo, la API rechaza el esquema del albarán o falta saldo), no seguir: se analiza con el usuario. Tras
  corregir la causa, la piloto se repite con otro id (por ejemplo `<id>-b`), con un visto bueno nuevo; lo gastado en la
  anterior sigue contando para el tope, y ese id nuevo es el que se usa en 9.3 y 9.4.
- [x] 9.3 **Pasada completa (solo con un visto bueno explícito nuevo del usuario, después de ver la piloto).**
  `--run=<id> --phase=full --confirm-spend`. Si para por `INTERRUPTED`, se reanuda con la misma orden tras avisar al usuario;
  si para por `CAP_REACHED`, no se sube el tope sin su permiso.
- [x] 9.4 Revisar `docs/evaluacion/<id>/` (que no tenga la clave ni rutas absolutas) y escribir en `docs/bitacora.md` la lectura
  humana de los resultados: qué modelo conviene, qué campos falla cada uno, el gasto real frente al estimado y las limitaciones
  del dataset sintético.
