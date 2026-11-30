# Proposal: define-document-domain

## Why

Es el primer cambio del proyecto y todavía no hay código ni specs. Antes de leer PDF o llamar a un LLM hace falta
fijar qué es un documento soportado, qué forma tiene un resultado de extracción y qué reglas deciden si ese
resultado se acepta o se manda a revisión. Si esto se define primero, los cambios siguientes (PDF/OCR, adaptador de
Claude, revisión, evaluación) se pueden construir y probar contra un contrato estable, sin gastar llamadas reales.

## What Changes

- Se crea el esqueleto del backend: proyecto Spring Boot (Java 21, Maven wrapper) en `backend/` con los paquetes por
  módulo de `CLAUDE.md` (`document`, `processing`, `extraction`, `validation`, `review`, `evaluation`). Sin endpoints,
  sin base de datos.
- Se definen los tipos de documento `INVOICE`, `DELIVERY_NOTE` y `UNSUPPORTED`, cómo se representa una clasificación
  ambigua y qué decisión se toma en cada caso (extraer, marcar como no soportado o mandar a revisión).
- Se define el contrato del resultado de extracción normalizado: cada campo es `{ value, page, quote }`, un campo
  ausente es `value: null` sin página ni cita, y se fijan los campos de factura y de albarán.
- Se definen las reglas de normalización de fechas (ISO-8601), importes (decimal exacto, con coma o punto decimal y
  separador de miles), porcentajes, moneda (ISO 4217, nunca inferida) y NIF/CIF/NIE.
- Se crean los esquemas JSON de la salida bruta por tipo de documento (factura y albarán), que se usarán más
  adelante como salida estructurada del LLM.
- Se definen las reglas de validación deterministas (coherencia de importes con tolerancia ±0,01, dígito de control
  de NIF/CIF/NIE, fechas, campos obligatorios, cantidades de albarán y respaldo de cada campo con su cita) y la
  decisión global `VALID` / `NEEDS_REVIEW`.
- Se define la interfaz `DocumentExtractor` en el módulo `extraction` y un extractor falso para los tests. El
  resultado deja previstos unos metadatos de extracción opcionales (proveedor, modelo, versión de prompt, tokens,
  latencia y coste estimado) para que el adaptador real los rellene sin cambiar el contrato. No se añade ningún SDK
  de LLM.

Añadidos derivados de la petición que conviene señalar:

- El albarán incorpora `total` y `currency` opcionales, porque la regla «si es valorado, la suma de líneas debe ser
  coherente con el total si existe» necesita un total en el que apoyarse.
- La comprobación del dígito de control de NIF/CIF/NIE se aplica también al NIF de proveedor y cliente del albarán
  cuando aparece.

Decisiones del usuario incorporadas tras la revisión:

- La base imponible (`taxableBase`) es obligatoria en la factura.
- `receiptSignaturePresent` solo admite `true` (con cita que lo respalde) o ausente; nunca se infiere `false`.
- Al normalizar un NIF se quita el prefijo `ES`; los identificadores extranjeros siguen siendo inválidos.
- Solo los hallazgos `ERROR` mandan a revisión; los `WARNING` se informan sin cambiar la decisión.

## Capabilities

### New Capabilities

- `document-classification`: tipos de documento soportados, representación de la clasificación (incluida la
  ambigua) y decisión de enrutado: extraer, marcar como `UNSUPPORTED` o mandar a revisión.
- `extraction-schema`: contrato del resultado normalizado (`{ value, page, quote }`), campos de factura y albarán,
  reglas de normalización, esquemas JSON de salida bruta y contrato del extractor de documentos.
- `field-validation`: reglas de validación deterministas, hallazgos con severidad y campo afectado, comprobación de
  respaldo de las citas y decisión global `VALID` / `NEEDS_REVIEW`.

### Modified Capabilities

Ninguna (no hay specs previas).

## Impact

- Código nuevo: `backend/` (proyecto Maven con wrapper), paquetes `extraction` y `validation` con su lógica y sus
  tests; el resto de paquetes de módulo se crean vacíos.
- Recursos nuevos: `backend/src/main/resources/schemas/invoice.schema.json` y
  `backend/src/main/resources/schemas/delivery-note.schema.json`.
- Dependencias: Spring Boot (última versión estable compatible con Java 21; verificar en start.spring.io al
  implementar), Jackson, JUnit 5, AssertJ, un validador de JSON Schema y ArchUnit, estos dos solo para tests.
- Ningún coste de LLM: ningún test ni componente llama a un proveedor real.

## Fuera de este cambio

- Lectura de PDF con PDFBox y OCR con Tesseract (el texto por página llega como entrada).
- Llamadas a un LLM, adaptador de Anthropic, prompts y el cálculo real de tokens, latencia y coste (aquí solo se
  reserva el hueco en el resultado).
- Quién produce la clasificación (el clasificador real); aquí solo se define su resultado y la decisión de enrutado.
- API REST, frontend, PostgreSQL, Docker Compose y persistencia de estados.
- Flujo de revisión humana (aquí solo se decide que un documento necesita revisión).
- Dataset etiquetado, evaluación y comparación de modelos.
- Comprobar cantidad × precio unitario = importe en cada línea de factura o albarán.
- Facturas rectificativas, recargo de equivalencia, identificadores fiscales extranjeros y NIF especiales K/L/M.
