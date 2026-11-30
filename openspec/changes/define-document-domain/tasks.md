# Tasks: define-document-domain

Reglas para todas las tareas: JUnit 5 + AssertJ; ningún test llama a un LLM real ni necesita red o claves; cada
test cita su requisito (`// Spec: <capability> / Requirement: <nombre>`). Verificación común: `./mvnw verify` desde
`backend/` termina en verde.

## 1. Esqueleto del backend

- [ ] 1.1 Generar en `backend/` un proyecto Maven con wrapper (Java 21, Spring Boot en la última versión estable compatible con Java 21, verificada en start.spring.io) con `spring-boot-starter`, `spring-boot-starter-json` y `spring-boot-starter-test`, sin `web` ni base de datos; verificar que `./mvnw verify` pasa con el test de arranque del contexto.
- [ ] 1.2 Crear los paquetes de módulo `document`, `processing`, `extraction`, `validation`, `review` y `evaluation` bajo el paquete base, cada uno con `package-info.java` que describa su responsabilidad; verificar que existen y que compila.
- [ ] 1.3 Añadir ArchUnit (scope `test`) con dos reglas: ningún módulo usa el subpaquete `internal` de otro y nada fuera de `extraction.adapter..` depende de `com.anthropic..`; verificar que el test de arquitectura pasa (Spec: extraction-schema / Requirement: Independencia del proveedor de LLM).

## 2. Tipos de documento y campo extraído

- [ ] 2.1 Implementar `DocumentType` y la conversión desde texto que rechaza valores desconocidos; tests de los escenarios de «Tipos de documento cerrados».
- [ ] 2.2 Implementar `ExtractedField<T>` con sus invariantes y `absent()`; tests de los escenarios de «Forma de un campo extraído» (presente, ausente, valor nulo con evidencia, página 0).

## 3. Clasificación y enrutado

- [ ] 3.1 Implementar `ClassificationResult` (candidatos no vacíos y sin duplicados, motivo no nulo ni en blanco, `resolvedType()`) y `RoutingDecision` sellada con `Extract`, `Unsupported` y `NeedsReview`; tests de los escenarios de «Representación del resultado de clasificación» y «Decisión de enrutado según la clasificación».

## 4. Normalización de valores

- [ ] 4.1 Implementar el parser de fechas (patrones numéricos, `d de <mes> de yyyy` con tabla de meses en español y `ResolverStyle.STRICT`); tests de todos los escenarios de «Normalización de fechas», incluidos `"27 de noviembre de 2026"` y `"27 November 2026"`.
- [ ] 4.2 Implementar el parser de importes y cantidades con el algoritmo del design, sin `double`; tests de todos los escenarios de «Normalización de importes y cantidades», incluidos `"1.250"` ambiguo, `"1 250"`, espacio duro U+00A0, `"12 50,00"`, `"1.25,50"`, `"181,50 EUR"`, `"181,50€"`, `"181,50 aprox."` y `"-50,00"`.
- [ ] 4.3 Implementar los parsers de porcentaje, moneda e identificador fiscal (con eliminación del prefijo `ES`); tests de los escenarios de «Normalización de porcentajes», «Normalización de la moneda» y «Normalización de identificadores fiscales».

## 5. Esquemas JSON y resultado normalizado

- [ ] 5.1 Escribir `backend/src/main/resources/schemas/invoice.schema.json` y `delivery-note.schema.json` (draft 2020-12, con `page` `minimum: 1` y `receiptSignaturePresent` `enum: [true, null]`) y añadir `com.networknt:json-schema-validator` en scope `test`; tests con fixtures en `src/test/resources/fixtures/raw/` para los escenarios de «Esquemas JSON de la salida bruta» (válido, falta `quote`, propiedad `iban`, página 0, firma `false`).
- [ ] 5.2 Definir los `record` del resultado normalizado de factura (cabecera, partes, líneas, `taxBreakdown`, `withholding`) y de albarán (cabecera, partes, líneas, `total`, `currency`), con `FormatIssue`, `ExtractionMetadata` opcional y la interfaz sellada del resultado; tests de los escenarios de «Metadatos de la extracción» (completos, tokens negativos, modelo en blanco, versión de prompt nula o en blanco, coste `-0.01`); test de alineación que compara las rutas hoja del esquema con las de los `record` (escenario «Esquema y modelo alineados»).
- [ ] 5.3 Implementar el normalizador de salida bruta de factura usando los parsers del grupo 4 y generando las rutas de campo; tests de los escenarios de «Campos de cabecera de la factura», «Emisor y receptor de la factura», «Líneas de la factura», «Impuestos de la factura», «Cualquier campo puede llegar ausente», «Los campos ausentes no se infieren» e «Incidencias de formato» (incluidas página bruta 0 y valor nulo con evidencia).
- [ ] 5.4 Implementar el normalizador de salida bruta de albarán y el cálculo de «es valorado»; tests de los escenarios de «Campos de cabecera del albarán», «Firma de recepción solo afirmativa», «Proveedor y cliente del albarán» y «Líneas del albarán».

## 6. Contrato del extractor

- [ ] 6.1 Definir la interfaz `DocumentExtractor` y la comprobación compartida de precondiciones; crear `FakeDocumentExtractor` en `src/test/java` (lee una fixture bruta, usa el normalizador real y cuenta invocaciones); tests de los escenarios de «Contrato del extractor de documentos» y del escenario «El extractor falso no aporta metadatos».
- [ ] 6.2 Implementar `ExtractionService.process(classification, pageTexts)` que solo invoca al extractor con `Extract`; tests con el extractor falso de los escenarios de «Solo se extraen documentos soportados y no ambiguos» (0 invocaciones con `UNSUPPORTED` y ambiguo, 1 con `INVOICE`).

## 7. Validación

- [ ] 7.1 Implementar `Finding`, `Severity`, `FindingCode`, `ValidationReport` y el cálculo de la decisión global a partir de una lista de hallazgos; tests unitarios con listas sintéticas (sin hallazgos → `VALID`; solo `WARNING` → `VALID`; un `ERROR` → `NEEDS_REVIEW`; los hallazgos se devuelven todos y en orden). Los escenarios de la spec se prueban en 7.7.
- [ ] 7.2 Implementar el comprobador de NIF/CIF/NIE (con la tabla de letras del CIF) y la regla que lo aplica a `issuer`, `recipient`, `supplier` y `customer`; tests de todos los escenarios de «Identificador fiscal con control válido» y «Letras y carácter de control del CIF».
- [ ] 7.3 Implementar la regla de respaldo de citas con la normalización de espacios (incluidos U+00A0 y U+202F) y mayúsculas; tests de todos los escenarios de «Respaldo de cada campo con su cita».
- [ ] 7.4 Implementar la regla que convierte incidencias de formato en `FORMATO_INVALIDO` y devuelve el conjunto de rutas ya señaladas; test unitario de la regla: una incidencia en `issueDate` con `"31/02/2026"` produce un `FORMATO_INVALIDO` `ERROR` en `issueDate` con ese texto en el mensaje.
- [ ] 7.5 Implementar las reglas de factura en dos fases (obligatorios con `taxableBase` incluido, sin duplicar lo que ya tiene `FORMATO_INVALIDO`; después suma de líneas, total, cuota de IVA y vencimiento con `REGLA_NO_EVALUABLE` según el orden de entradas y saltando rutas ya señaladas); tests de los escenarios de «Campos obligatorios de la factura», «Suma de líneas igual a la base imponible», «Total coherente con base, IVA e IRPF» (incluida retención parcial), «Cuota de IVA coherente con base y tipo», «Regla de coherencia no evaluable» (salvo «Cuota de IVA ausente» y «Orden de entradas en la regla del total», que necesitan la deduplicación y se prueban en 7.7) y «Vencimiento posterior o igual a la emisión».
- [ ] 7.6 Implementar las reglas de albarán: obligatorios, al menos una línea, cantidades positivas y coherencia del albarán valorado; tests de los escenarios de «Campos obligatorios del albarán», «Albarán con al menos una línea», «Cantidades de albarán positivas» y «Albarán valorado coherente con su total» (incluido no valorado con total `75.00`).
- [ ] 7.7 Componer los validadores completos de factura y albarán (todas las reglas, orden fijo, deduplicación de hallazgos con el mismo código y la misma ruta) y probar contra ellos los escenarios de «Hallazgos de validación», «Decisión global», «Incidencias de formato como hallazgos» (exactamente un hallazgo en `issueDate`, sin `CAMPO_OBLIGATORIO_AUSENTE`), «Cuota de IVA ausente» y «Orden de entradas en la regla del total» (exactamente un `REGLA_NO_EVALUABLE` en `taxBreakdown[0].amount`); verificar con `./mvnw verify`.

## 8. Verificación de integración

- [ ] 8.1 Test de extremo a extremo sin LLM: fixture bruta de la factura de 181,50 → extractor falso → normalización → validación con el texto por página, que da `VALID`; y la misma fixture con total `"180,00"`, que da `NEEDS_REVIEW` con `TOTAL_INCOHERENTE`. Verificar con `./mvnw -o verify` desde `backend/`, con las dependencias ya descargadas en el repositorio local de Maven y sin la variable `ANTHROPIC_API_KEY` definida (escenario «Los tests no llaman a un LLM real»).
- [ ] 8.2 Comprobar la trazabilidad: cada `#### Scenario` de los tres deltas tiene al menos un test que cita su requisito; verificar con una búsqueda de `// Spec:` en `backend/src/test`.

## Workflow follow-up

- Revisión de la spec por `spec-reviewer` y aprobación humana antes de implementar.
- Tras implementar: `code-reviewer`, `qa-evaluator`, aprobación humana y `openspec archive define-document-domain`.
