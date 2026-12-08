## ADDED Requirements

### Requirement: Flujo de eventos en la prueba de humo
La prueba de humo DEBE (MUST) comprobar el flujo de eventos de `POST /api/documents` en la demo, con la clave vacía y sin
llamar al LLM.

#### Scenario: Flujo sin clave y flujo de un duplicado
- **DADO** (GIVEN) la prueba de humo, con la clave vacía ya comprobada dentro del contenedor y `scripts/smoke/blanco.pdf` ya
  subido, antes de recrear los contenedores
- **CUANDO** (WHEN) envía `scripts/smoke/factura.pdf` y `scripts/smoke/blanco.pdf` con `Accept: text/event-stream`
- **ENTONCES** (THEN) el flujo de `factura.pdf` tiene exactamente `step` `PDF_READING`, `step` `CLASSIFICATION` con `model`
  `"claude-haiku-5-5"` y `error` con `status` `503` y `type` `"urn:docintel:problem:llm-not-configured"`
- **Y** el de `blanco.pdf` tiene un único evento, `document`, con `created` `false` y el `id` ya conocido
