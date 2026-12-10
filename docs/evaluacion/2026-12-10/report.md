# Evaluación de modelos: 2026-12-10

## Configuración

- Dataset: v1 (manifiesto `683359f4cdfce46183af5c3e88171d0c70801c0c20bd25f80b633544ad8cdf19`)
- Modelos: claude-haiku-5-5, claude-sonnet-5-5, claude-opus-5-5
- Clasificador: claude-haiku-5-5
- Proveedor: anthropic, effort low, max_tokens 16000, reintentos 0, tiempo máximo 600 s
- Prompts: factura v1, albarán v1 (`f352263bf65fb0c09267e9721619d6f327e892cd669ad82b692ca17b30a5a940`)
- Tope de gasto acumulado: 4.0000 USD; gasto de esta ejecución: 1.9176 USD; gasto acumulado de todas: 1.9176 USD
- Conjunto común: 26 de 26 documentos
- Conjunto común de extracción: 26 de 26 documentos

## Tabla comparativa

| Modelo | Clasificación | Campos | Campos con valor | Inventados | Líneas | Líneas exactas | Desglose IVA | Citas sin respaldo | Acuerdo decisión | Errores sembrados | Latencia media | Latencia p90 | Tokens extracción (entrada/salida) | Coste total (USD) | Coste por documento (USD) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| claude-haiku-5-5 | 100.0 % (26/26) | 99.5 % (381/383) | 99.3 % (284/286) | 0 | 95.3 % (143/150) | 100.0 % (23/23) | 100.0 % (20/20) | 0.0 % (0/997) | 92.3 % (24/26) | 100.0 % (6/6) | 8714 ms | 16968 ms | 61001 / 65357 | 0.0436 | 0.0017 |
| claude-sonnet-5-5 | 100.0 % (26/26) | 99.5 % (381/383) | 99.3 % (284/286) | 0 | 73.3 % (110/150) | 95.7 % (22/23) | 100.0 % (20/20) | 0.0 % (0/848) | 84.6 % (22/26) | 100.0 % (6/6) | 10130 ms | 13324 ms | 61001 / 45550 | 0.5823 | 0.0224 |
| claude-opus-5-5 | 100.0 % (26/26) | 99.5 % (381/383) | 99.3 % (284/286) | 0 | 98.0 % (147/150) | 100.0 % (23/23) | 100.0 % (20/20) | 0.0 % (0/998) | 92.3 % (24/26) | 100.0 % (6/6) | 15753 ms | 32564 ms | 61001 / 52153 | 1.2918 | 0.0497 |

La clasificación la hace el mismo clasificador para los tres modelos y se calcula sobre el conjunto común; el resto de la calidad, sobre el conjunto común de extracción.

## Conclusión automática

Mejor relación calidad/coste: **claude-haiku-5-5** (menor coste por documento entre los modelos a 2,0 puntos o menos del mejor acierto global por campo).

## Campos que falla cada modelo

| Campo | Modelo | OMITIDO | INVENTADO | DISTINTO | SIN_EXTRACCION |
|---|---|---|---|---|---|
| withholding.amount | claude-haiku-5-5 | 0 | 0 | 2 | 0 |
| withholding.amount | claude-sonnet-5-5 | 0 | 0 | 2 | 0 |
| withholding.amount | claude-opus-5-5 | 0 | 0 | 2 | 0 |

## Detalle de los fallos

| Documento | Modelo | Campo | Resultado | Esperado | Extraído |
|---|---|---|---|---|---|
| inv-04 | claude-haiku-5-5 | withholding.amount | DISTINTO | 71.96 | -71.96 |
| inv-05 | claude-haiku-5-5 | withholding.amount | DISTINTO | 13.67 | -13.67 |
| inv-04 | claude-sonnet-5-5 | withholding.amount | DISTINTO | 71.96 | -71.96 |
| inv-05 | claude-sonnet-5-5 | withholding.amount | DISTINTO | 13.67 | -13.67 |
| inv-04 | claude-opus-5-5 | withholding.amount | DISTINTO | 71.96 | -71.96 |
| inv-05 | claude-opus-5-5 | withholding.amount | DISTINTO | 13.67 | -13.67 |

## Documentos

| Documento | Tipo esperado | Decisión esperada | Conjunto común | Conjunto de extracción | claude-haiku-5-5 | claude-sonnet-5-5 | claude-opus-5-5 |
|---|---|---|---|---|---|---|---|
| inv-01 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-02 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-03 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-04 | INVOICE | VALID | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| inv-05 | INVOICE | VALID | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| inv-06 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-07 | INVOICE | VALID | sí | sí | VALID | NEEDS_REVIEW | VALID |
| inv-08 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-09 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-10 | INVOICE | VALID | sí | sí | VALID | NEEDS_REVIEW | VALID |
| inv-11 | INVOICE | VALID | sí | sí | VALID | VALID | VALID |
| inv-12 | INVOICE | NEEDS_REVIEW | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| inv-13 | INVOICE | NEEDS_REVIEW | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| inv-14 | INVOICE | NEEDS_REVIEW | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| inv-15 | INVOICE | NEEDS_REVIEW | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| dn-01 | DELIVERY_NOTE | VALID | sí | sí | VALID | VALID | VALID |
| dn-02 | DELIVERY_NOTE | VALID | sí | sí | VALID | VALID | VALID |
| dn-03 | DELIVERY_NOTE | VALID | sí | sí | VALID | VALID | VALID |
| dn-04 | DELIVERY_NOTE | VALID | sí | sí | VALID | VALID | VALID |
| dn-05 | DELIVERY_NOTE | VALID | sí | sí | VALID | VALID | VALID |
| dn-06 | DELIVERY_NOTE | VALID | sí | sí | VALID | VALID | VALID |
| dn-07 | DELIVERY_NOTE | NEEDS_REVIEW | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| dn-08 | DELIVERY_NOTE | NEEDS_REVIEW | sí | sí | NEEDS_REVIEW | NEEDS_REVIEW | NEEDS_REVIEW |
| uns-01 | UNSUPPORTED | UNSUPPORTED | sí | sí | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED |
| uns-02 | UNSUPPORTED | UNSUPPORTED | sí | sí | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED |
| uns-03 | UNSUPPORTED | UNSUPPORTED | sí | sí | UNSUPPORTED | UNSUPPORTED | UNSUPPORTED |

## Notas

- Dataset sintético: PDF limpios con tres maquetaciones; los documentos reales serán peores.
- El coste es estimado con los precios configurados, no la factura del proveedor.
- La clasificación la hace siempre el mismo clasificador; su acierto se da aparte y no es mérito del modelo.
- Con pocos documentos, una diferencia de pocos puntos no es concluyente: mira los recuentos absolutos.
