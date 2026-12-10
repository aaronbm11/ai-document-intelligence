# Propuesta: add-model-evaluation

## Why

El proyecto extrae con `claude-opus-5-5` porque se eligió así al principio, pero ningún dato dice si compensa. Sonnet 5.5
cuesta la mitad y Haiku 5.5, cuarenta veces menos. Sin una medida repetible, no se puede decidir el modelo de extracción, ni
saber si un cambio de prompt mejora o empeora, ni enseñar en el portfolio qué calidad tiene la extracción. CLAUDE.md lo incluye
en el alcance: «evaluación con dataset etiquetado y comparación de modelos». El módulo `evaluation` existe, pero está vacío.

## What Changes

- **Dataset sintético y etiquetado `v1`**, versionado en `evaluation/dataset/v1/`: 26 PDF (15 facturas, 8 albaranes y 3 no
  soportados) con su etiqueta JSON. Los crea un generador determinista en Java con PDFBox, con semilla fija, a partir de los
  mismos datos con los que dibuja el PDF. Así nadie etiqueta a mano. Incluye tres maquetaciones, varios tipos de IVA, IRPF,
  albaranes con y sin importes o firma, documentos de varias páginas, 4 escaneados sin texto (pasan por el OCR) y 6 con
  errores a propósito. Cada etiqueta dice además qué decisión de validación se espera.
- **Puerto `DocumentExtractorFactory`** en `extraction`, con su implementación de Claude: da un extractor por modelo, con la
  misma configuración que el de la demo (mismo `effort` `low` explícito y mismos `max_tokens`), y los precios de cada modelo.
  La evaluación no conoce el adaptador ni el SDK.
- **Ejecutor manual de la evaluación** (`./mvnw -Peval spring-boot:run …`), en un contexto de Spring propio sin base de datos
  ni servidor web. Lleva cada PDF por el `DocumentPipeline` real (PDF, OCR, clasificación con Haiku 5.5, extracción y
  validación) con Haiku 5.5, Sonnet 5.5 y Opus 5.5. No forma parte de ningún test ni de `./mvnw verify`.
- **Control del gasto:**
  - Sin `--confirm-spend`, solo muestra el plan y el coste estimado, sin llamar a la API ni escribir nada.
  - Un tope de gasto acumulado entre todas las ejecuciones (por defecto 4 USD, como mucho 4,50): el ejecutor para antes de
    cada par (documento, modelo) si su coste en el peor caso haría superar el tope. Las llamadas que fallan sin metadatos se
    imputan con su peor caso, y la evaluación corre sin reintentos del SDK y con un tiempo máximo de 600 s.
  - Un `REQUEST_REJECTED` (que también puede ser falta de saldo) aborta la ejecución en vez de contar como resultado.
  - Una piloto con 2 documentos por modelo mide el coste real. La pasada completa exige que la piloto haya terminado y la
    lanza el usuario aparte. Para repetir una piloto fallida se usa otro `--run`.
  - Cada resultado se guarda en cuanto llega, y una ejecución cortada se reanuda sin repetir llamadas ya pagadas.
- **Métricas por modelo:** acierto de la clasificación, acierto por campo con reglas de comparación precisas y tabla de qué
  campos falla cada modelo, acierto de líneas y del desglose de IVA, citas sin respaldo, acuerdo con la decisión esperada,
  detección de los errores sembrados, latencia media y p90, tokens y coste total y por documento. Las métricas de extracción y
  la conclusión usan solo los documentos que los tres pipelines clasificaron bien; la clasificación se informa aparte.
- **Informe** en Markdown y JSON en `docs/evaluacion/<id>/`, con la tabla comparativa y una conclusión de calidad frente a
  coste, junto con los resultados brutos. Nunca lleva la clave ni rutas absolutas.
- **Reglas de arquitectura:** `evaluation` puede usar el núcleo de `document` (para reutilizar `DocumentPipeline` tal cual),
  pero no su API, su persistencia ni su configuración. Nadie depende de `evaluation`.

## Capacidades afectadas

- **Nuevas:**
  - `evaluation-dataset`: dataset sintético, formato de las etiquetas, generador, composición y coherencia de la verdad de
    referencia.
  - `model-evaluation`: ejecutor, control del gasto, reanudación, comparación, métricas e informe.
- **Modificadas:**
  - `extraction-schema`: nuevo puerto `DocumentExtractorFactory`, con `ExtractorSettings` y `TokenPrice`.
  - `claude-extraction`: implementación `ClaudeDocumentExtractorFactory` y su bean.
  - `document-pipeline`: el requisito «Independencia del módulo document» permite que `evaluation` use el núcleo de `document`.

## Fuera de este cambio

- Cambiar el modelo de extracción por defecto de la demo. Si la evaluación lo aconseja, será otro cambio.
- Comparar modelos de clasificación: se mide el acierto de Haiku 5.5, pero no se prueba otro clasificador.
- Comparar niveles de `effort`, versiones de prompt u otros proveedores. El diseño lo permite, pero no se ejecuta.
- Repetir la pasada para medir la variabilidad entre ejecuciones: hay una sola pasada por presupuesto.
- Documentos reales o de clientes. El dataset es solo sintético.
- Pantalla de evaluación en la web y endpoints de la API.
- Integración continua: la evaluación nunca se ejecuta automáticamente.
- Ajustar prompts o reglas de validación según los resultados.

## Impacto

- **Código:** paquetes nuevos en `com.docintel.evaluation`; el puerto en `extraction` y su implementación en
  `extraction.adapter.claude`; cambios en `ArchitectureTest`. `DocumentPipeline` no cambia.
- **Repositorio:** `evaluation/dataset/v1/` (unos 26 PDF pequeños y sus etiquetas, menos de 3 MB) y `docs/evaluacion/<id>/`.
- **Build:** perfiles de Maven nuevos, `eval` (ejecutor) y `dataset` (regenerar el dataset). `./mvnw verify` sigue sin llamar
  a ningún LLM.
- **Demo:** no se toca. El ejecutor no usa PostgreSQL, no abre puertos y no lee `.env`.
- **Coste:** cero al desarrollar y en los tests. La piloto cuesta unos 0,11 USD y la pasada completa unos 1,5 USD (2,3 USD con
  margen; cálculo en `design.md`). El tope, de 4 USD por defecto, para antes de pasarse según las estimaciones. Las dos ejecuciones reales solo se hacen con el visto bueno
  explícito del usuario.
