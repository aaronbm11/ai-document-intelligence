# Spec Delta: document-classification

## Purpose

Define los tipos de documento que el sistema admite (facturas y albaranes), cómo se representa el resultado de
clasificar un documento, incluida la clasificación ambigua, y qué ocurre con el documento según ese resultado.

## ADDED Requirements

### Requirement: Tipos de documento cerrados
El sistema DEBE (MUST) reconocer exactamente tres tipos de documento: `INVOICE` (factura), `DELIVERY_NOTE`
(albarán) y `UNSUPPORTED` (cualquier otro documento). NO DEBE aceptar otros valores de tipo.

#### Scenario: Conjunto de tipos
- **DADO** (GIVEN) el catálogo de tipos de documento del sistema
- **CUANDO** (WHEN) se enumeran sus valores
- **ENTONCES** (THEN) son exactamente `INVOICE`, `DELIVERY_NOTE` y `UNSUPPORTED`, en ese orden

#### Scenario: Tipo desconocido rechazado
- **DADO** (GIVEN) un resultado de clasificación que trae el tipo `"CONTRACT"`
- **CUANDO** (WHEN) se convierte al modelo de dominio
- **ENTONCES** (THEN) la conversión falla con un error que indica que `CONTRACT` no es un tipo válido
- **Y** no se crea ningún resultado de clasificación

### Requirement: Representación del resultado de clasificación
Un resultado de clasificación DEBE (MUST) contener una lista no vacía y sin duplicados de tipos candidatos y un
motivo en texto libre no nulo ni en blanco. Si hay un único candidato, ese es el tipo del documento. Si hay más de uno, la clasificación
es ambigua y el resultado NO DEBE exponer un tipo resuelto.

#### Scenario: Un único candidato
- **DADO** (GIVEN) un resultado de clasificación con candidatos `[INVOICE]` y motivo `"Contiene 'FACTURA Nº F-2026/001'"`
- **CUANDO** (WHEN) se consulta el resultado
- **ENTONCES** (THEN) el tipo resuelto es `INVOICE`
- **Y** el resultado no es ambiguo

#### Scenario: Varios candidatos
- **DADO** (GIVEN) un resultado de clasificación con candidatos `[INVOICE, DELIVERY_NOTE]` y motivo `"Encabezado 'ALBARÁN-FACTURA'"`
- **CUANDO** (WHEN) se consulta el resultado
- **ENTONCES** (THEN) el resultado es ambiguo
- **Y** no hay tipo resuelto

#### Scenario: Lista de candidatos vacía
- **DADO** (GIVEN) una lista de candidatos vacía
- **CUANDO** (WHEN) se intenta crear un resultado de clasificación
- **ENTONCES** (THEN) la creación falla con un error de argumento inválido

#### Scenario: Motivo nulo o en blanco
- **DADO** (GIVEN) una lista de candidatos `[INVOICE]` y un motivo `null` o `"   "`
- **CUANDO** (WHEN) se intenta crear un resultado de clasificación
- **ENTONCES** (THEN) la creación falla con un error de argumento inválido en ambos casos

#### Scenario: Candidatos duplicados
- **DADO** (GIVEN) una lista de candidatos `[INVOICE, INVOICE]`
- **CUANDO** (WHEN) se intenta crear un resultado de clasificación
- **ENTONCES** (THEN) la creación falla con un error de argumento inválido

### Requirement: Decisión de enrutado según la clasificación
A partir de un resultado de clasificación, el sistema DEBE (MUST) decidir exactamente una de estas salidas:
`EXTRACT` con el tipo resuelto (si el único candidato es `INVOICE` o `DELIVERY_NOTE`), `UNSUPPORTED` (si el único
candidato es `UNSUPPORTED`) o `NEEDS_REVIEW` (si la clasificación es ambigua).

#### Scenario: Factura va a extracción
- **DADO** (GIVEN) un resultado de clasificación con candidatos `[INVOICE]`
- **CUANDO** (WHEN) se decide el enrutado
- **ENTONCES** (THEN) la decisión es `EXTRACT` con tipo `INVOICE`

#### Scenario: Albarán va a extracción
- **DADO** (GIVEN) un resultado de clasificación con candidatos `[DELIVERY_NOTE]`
- **CUANDO** (WHEN) se decide el enrutado
- **ENTONCES** (THEN) la decisión es `EXTRACT` con tipo `DELIVERY_NOTE`

#### Scenario: Contrato marcado como no soportado
- **DADO** (GIVEN) un documento que es un contrato de arrendamiento, cuya clasificación tiene candidatos `[UNSUPPORTED]` y motivo `"Contrato de arrendamiento, no es factura ni albarán"`
- **CUANDO** (WHEN) se decide el enrutado
- **ENTONCES** (THEN) la decisión es `UNSUPPORTED`

#### Scenario: Ambigüedad entre factura y no soportado
- **DADO** (GIVEN) un resultado de clasificación con candidatos `[INVOICE, UNSUPPORTED]`
- **CUANDO** (WHEN) se decide el enrutado
- **ENTONCES** (THEN) la decisión es `NEEDS_REVIEW`
- **Y** la decisión conserva los candidatos `[INVOICE, UNSUPPORTED]` y el motivo para quien revise

### Requirement: Solo se extraen documentos soportados y no ambiguos
El sistema DEBE (MUST) invocar al extractor de documentos únicamente cuando la decisión de enrutado es `EXTRACT`, y
siempre con el tipo resuelto. Con `UNSUPPORTED` o `NEEDS_REVIEW` NO DEBE invocar al extractor y DEBE devolver la
decisión sin resultado de extracción.

#### Scenario: Documento no soportado no llega al extractor
- **DADO** (GIVEN) un extractor falso que cuenta sus invocaciones
- **Y** un documento con clasificación `[UNSUPPORTED]` y texto `{1: "CONTRATO DE ARRENDAMIENTO DE LOCAL"}`
- **CUANDO** (WHEN) se procesa el documento
- **ENTONCES** (THEN) el resultado es `UNSUPPORTED` sin resultado de extracción
- **Y** el extractor falso registra 0 invocaciones

#### Scenario: Documento ambiguo no llega al extractor
- **DADO** (GIVEN) un extractor falso que cuenta sus invocaciones
- **Y** un documento con clasificación `[INVOICE, DELIVERY_NOTE]`
- **CUANDO** (WHEN) se procesa el documento
- **ENTONCES** (THEN) el resultado es `NEEDS_REVIEW` sin resultado de extracción
- **Y** el extractor falso registra 0 invocaciones

#### Scenario: Factura llega al extractor con su tipo
- **DADO** (GIVEN) un extractor falso que cuenta sus invocaciones
- **Y** un documento con clasificación `[INVOICE]` y texto `{1: "FACTURA Nº F-2026/001"}`
- **CUANDO** (WHEN) se procesa el documento
- **ENTONCES** (THEN) el extractor falso registra 1 invocación con tipo `INVOICE` y el texto `{1: "FACTURA Nº F-2026/001"}`
- **Y** el resultado es `EXTRACT` con el resultado de extracción que devolvió el extractor falso
