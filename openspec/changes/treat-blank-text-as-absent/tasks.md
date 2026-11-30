# Tareas: treat-blank-text-as-absent

Ningún test llama a un LLM real: todos usan las fixtures brutas de `src/test/resources/fixtures/raw/` y sus
modificaciones con `RawFixtures`. Cada test nuevo cita su requisito con
`// Spec: <capability> / Requirement: <nombre> / Scenario: <nombre>`.

## 1. Normalización

- [ ] 1.1 En `RawExtractionNormalizer.field(...)`, justo después del caso de valor nulo y antes de comprobar `page`/`quote` y de aplicar el parser, devolver `ExtractedField.absent()` sin incidencia si el valor bruto es una cadena vacía o formada solo por caracteres que cumplen `Spaces.isSpace`; añadir a `Spaces` un método `isBlank(String)` y actualizar el Javadoc de la clase. Tests unitarios de `Spaces.isBlank` (`""`, `"   "`, `" \t"`, `"\n\r"`, `"  "` → en blanco; `" a "`, `" - "` → no en blanco).
- [ ] 1.2 Tests de normalizador de factura (`InvoiceNormalizerTest`) para los escenarios de «Texto en blanco equivale a campo ausente»: «Número de factura vacío con evidencia», «Número de factura con solo espacios», «Espacio y tabulador en un campo opcional», «Solo espacios duros», «Campos de fecha, importe, porcentaje y moneda en blanco», «Valor en blanco con página no válida» (con sus dos variantes), «Texto con contenido se conserva sin recortar» e «Importe con contenido no numérico sigue siendo incidencia»; y el escenario nuevo «Campo bruto que no es un objeto» de «Incidencias de formato» (`number` como cadena suelta `""` → incidencia en `number`).
- [ ] 1.3 Tests de normalizador de albarán (`DeliveryNoteNormalizerTest`) para los escenarios «Campos del albarán en blanco» y «Firma de recepción como cadena en blanco».
- [ ] 1.4 Tests de los escenarios nuevos de «Normalización de identificadores fiscales» a nivel de normalizador: «NIF en blanco desde el origen» (`issuer.taxId` `"  "` → ausente, sin incidencias), «NIF reducido al prefijo de país» (`"ES"` → incidencia en `issuer.taxId` con texto, página y cita) y «NIF formado solo por separadores» (`customer.taxId` `" - "` del albarán → incidencia). Confirmar que `TaxIdNormalizer` no necesita cambios.
- [ ] 1.5 Comprobar que los tests existentes siguen pasando sin cambios: los parsers no cambian (por ejemplo, `AmountParser` sigue rechazando `""` a nivel de parser) y los requisitos modificados conservan su nombre, así que los comentarios `// Spec:` actuales siguen siendo válidos. Si algún test de normalizador esperaba una incidencia para una cadena en blanco, actualizarlo a la nueva regla.

## 2. Validación de extremo a extremo

- [ ] 2.1 En `InvoiceValidatorTest`, con la fixture `invoice-f-2026-001`, su texto de página, el normalizador real y el validador real, tests de los escenarios nuevos de «Campos obligatorios de la factura»: «Número de factura en blanco en la salida bruta» (`""` y `"   "`: un único `CAMPO_OBLIGATORIO_AUSENTE` en `number`, sin `FORMATO_INVALIDO` ni `SIN_RESPALDO`, `NEEDS_REVIEW`), «NIF del emisor en blanco en la salida bruta» (`" \t"`: un único `CAMPO_OBLIGATORIO_AUSENTE`, sin `NIF_INVALIDO`), «NIF del emisor reducido al prefijo de país» (`"ES"`: un único `FORMATO_INVALIDO` con `"ES"` en el mensaje, sin `CAMPO_OBLIGATORIO_AUSENTE`) y «Opcionales en blanco en la salida bruta» (`series` `"   "` y `paymentMethod` `""`: sin hallazgos, `VALID`).

## 3. Verificación

- [ ] 3.1 Comprobar la trazabilidad: cada `#### Scenario` de los deltas de este cambio (incluidos los copiados en los requisitos modificados) tiene al menos un test que cita su requisito; verificar con una búsqueda de `// Spec:` en `backend/src/test`.
- [ ] 3.2 Ejecutar `env -u ANTHROPIC_API_KEY ./mvnw -o -B verify` desde `backend/` con las dependencias ya descargadas: el build termina en verde y todos los tests pasan.

## Workflow follow-up

- Revisión de la spec por `spec-reviewer` y aprobación humana antes de implementar.
- Tras implementar: `code-reviewer`, `qa-evaluator`, aprobación humana y `openspec archive treat-blank-text-as-absent`.
