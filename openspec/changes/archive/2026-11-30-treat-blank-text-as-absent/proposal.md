# Propuesta: treat-blank-text-as-absent

## Por qué

En la revisión de código de `define-document-domain` se detectó un hueco en la spec: el normalizador acepta como
valor **presente** un texto bruto vacío o formado solo por espacios (`""`, `"   "`, `" \t"`, `"\u00A0"`). Por
ejemplo, `number: { value: "", page: 1, quote: "Factura nº" }` produce un número de factura «presente» con valor
vacío: no salta `CAMPO_OBLIGATORIO_AUSENTE` y la factura puede quedar `VALID` sin número.

Una cadena vacía es la forma típica en que un LLM dice «no lo encontré». La regla del proyecto es que un campo
ausente es `null` y que ningún dato dudoso se acepta en silencio, así que un valor en blanco debe tratarse igual
que un valor `null`: campo ausente, y la validación decide si eso es un error.

## Qué cambia

- **Nueva regla de normalización:** si el valor bruto de un campo hoja es una cadena vacía o compuesta solo por
  espacios en blanco (incluidos tabuladores, saltos de línea, U+00A0 y U+202F), el campo se normaliza como ausente
  (`{ value: null, page: null, quote: null }`) aunque traiga página o cita, y **sin** incidencia de formato, igual
  que el caso existente «Valor bruto nulo con evidencia».
- La regla se aplica de forma uniforme a cualquier campo cuyo valor bruto sea texto: textos libres, fechas,
  importes, cantidades, porcentajes, moneda, identificadores fiscales y, por robustez, también a
  `receiptSignaturePresent` si llega como cadena en blanco.
- **Identificadores fiscales:** un `taxId` en blanco desde el origen pasa a ausente sin incidencia; un `taxId` que
  solo queda vacío tras la limpieza (por ejemplo `"ES"` o `"-"`) sigue siendo una incidencia de formato.
- **Textos con contenido:** se siguen guardando tal cual, sin recortar espacios exteriores
  (`" Empresa Ejemplo SL "` se conserva así).
- **Validación:** como consecuencia, un campo obligatorio en blanco (por ejemplo `number` de una factura) produce
  `CAMPO_OBLIGATORIO_AUSENTE` y la decisión `NEEDS_REVIEW`; un campo opcional en blanco no produce hallazgos. Las
  reglas de validación no cambian: se añaden escenarios que fijan este comportamiento de extremo a extremo.

## Capacidades afectadas

- `extraction-schema`: se añade el requisito «Texto en blanco equivale a campo ausente» y se modifican
  «Normalización de identificadores fiscales» e «Incidencias de formato».
- `field-validation`: se modifica «Campos obligatorios de la factura» (solo escenarios nuevos; el texto normativo
  no cambia).

## Qué queda fuera

- Recortar los espacios exteriores de los textos con contenido (decisión del usuario al aprobar la spec: no se recortan).
- Tratar como ausentes los marcadores textuales de «no encontrado» (`"N/A"`, `"-"`, `"no consta"`, `"null"`): siguen
  siendo valores presentes o incidencias según el campo (decisión del usuario: fuera de alcance).
- Cambios en los esquemas JSON de la salida bruta (no se añade `minLength` ni patrones), en `ExtractedField` o en el
  contrato del extractor.
- Cambios en la regla de respaldo de citas, en los prompts o en cualquier adaptador de LLM (no existe ninguno aún).

## Decisiones confirmadas al aprobar la spec

1. Los textos con contenido no se recortan: `" Empresa Ejemplo SL "` se conserva tal cual.
2. U+2007 (espacio de cifra) y U+200B (espacio de anchura cero) no cuentan como blanco.
3. `receiptSignaturePresent` como cadena en blanco queda ausente sin incidencia, igual que el resto de campos.
4. Los marcadores `"N/A"`, `"-"` y `"no consta"` quedan fuera de alcance de este cambio.
