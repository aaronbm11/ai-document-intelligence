# Diseño: treat-blank-text-as-absent

## Contexto

`RawExtractionNormalizer` concentra en su método privado `field(...)` la lectura de cada campo hoja bruto: si
`value` es `null` (o falta) devuelve `ExtractedField.absent()` antes de mirar `page` y `quote`; después comprueba la
evidencia y, por último, aplica el parser del campo. Los campos de texto libre usan `Optional::of` como parser, así
que cualquier cadena, incluida `""`, se acepta. Los parsers tipados (fecha, importe, porcentaje, moneda,
identificador fiscal) devuelven vacío ante una cadena en blanco, lo que hoy produce una incidencia de formato.

## Decisiones

### 1. Un único punto de decisión: `field(...)`, justo después del caso nulo

La comprobación «cadena en blanco → ausente» se hace en `field(...)` inmediatamente después de la de valor nulo y
antes de validar `page`/`quote` y de llamar al parser. Así:

- Se aplica de forma uniforme a todos los campos hoja (texto libre, tipados y `receiptSignaturePresent`) sin tocar
  cada parser. Que `receiptSignaturePresent` en blanco quede ausente sin incidencia lo confirmó el usuario.
- Solo afecta al `value` de un campo bruto que es objeto: un campo bruto que no es objeto (por ejemplo, la cadena
  suelta `""`) sigue produciendo incidencia de formato, como hoy (`!node.isObject()`).
- Un valor en blanco con evidencia no válida (por ejemplo `page: 0`) queda ausente sin incidencia, igual que un
  valor nulo con `page: 0`: si no hay valor, no hay nada que respaldar ni que señalar.
- Los parsers tipados no cambian. `TaxIdNormalizer` sigue devolviendo vacío cuando no queda nada tras la limpieza,
  lo que mantiene la incidencia para `"ES"`, `"-"` o `" es . "`; como el texto en blanco ya no le llega, la
  distinción «en blanco desde el origen» frente a «vacío tras la limpieza» sale sola.

*Alternativa descartada:* cambiar el parser de texto (`Optional::of`) por uno que rechace cadenas en blanco.
Convertiría el caso en una incidencia de formato (`FORMATO_INVALIDO`), que es justo lo que no se quiere: un valor en
blanco es una ausencia, no un formato erróneo.

*Alternativa descartada:* impedir valores en blanco en el constructor de `ExtractedField`. Rompería la regla de que
la normalización nunca falla y movería una decisión de la salida bruta al modelo de dominio.

### 2. Qué es «en blanco»

Una cadena es en blanco si está vacía o si todos sus caracteres cumplen `Spaces.isSpace(char)` (ya existente en
`extraction.internal`): `Character.isWhitespace` (espacio, tabulador, saltos de línea, retorno de carro y demás
separadores Unicode que no son de no separación) más U+00A0 y U+202F. Se reutiliza ese helper para que «en blanco»
signifique lo mismo que «espacio exterior» en los parsers de importes y fechas.

Consecuencia conocida: U+2007 (espacio de cifra) y U+200B (espacio de anchura cero) no cuentan como espacio, igual que
hoy en los parsers. Una cadena formada solo por ellos sigue el camino normal (texto presente o incidencia). El usuario lo confirmó
al aprobar la spec.

### 3. Los textos con contenido no se recortan

Solo cambia el caso de la cadena completamente en blanco. `" Empresa Ejemplo SL "` se conserva tal cual, como hasta
ahora. Recortar los espacios exteriores es un cambio de comportamiento distinto (afecta a lo que verá quien revise y a
la comparación con el dataset de evaluación); el usuario confirmó al aprobar la spec que no se recortan. Los parsers
tipados siguen quitando los espacios exteriores con `Spaces.strip` antes de interpretar el valor, como hasta ahora.

## Riesgos

- **Pérdida de una señal:** un `""` del LLM deja de aparecer como incidencia en los campos tipados. Es intencionado:
  si el campo es obligatorio, la validación lo señala como `CAMPO_OBLIGATORIO_AUSENTE`; si es opcional, ausente es lo
  correcto.
- **Tests existentes:** ningún escenario archivado depende de que una cadena en blanco produzca una incidencia; si
  algún test unitario de parser lo comprobaba a nivel de normalizador, debe actualizarse para reflejar la nueva regla.
