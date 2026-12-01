# pdf-text-extraction Specification

## Purpose

Define cómo se valida un fichero PDF recibido y cómo se obtiene su texto por página: rechazos tipados antes de
procesar, texto nativo con PDFBox, OCR con Tesseract solo para las páginas sin texto útil, límites de recursos y
origen del texto de cada página, de modo que el resultado sirva directamente como entrada del extractor.

## Requirements

### Requirement: Entrada del procesamiento
El procesamiento DEBE (MUST) aceptar el contenido del fichero como `byte[]` o como `InputStream`, junto con un nombre
de fichero informativo que puede ser nulo. El nombre y su extensión NO DEBEN influir en ninguna decisión. Con
`InputStream`, el servicio NO DEBE cerrar el flujo. Un contenido nulo DEBE producir un error de argumento inválido.

#### Scenario: Mismo resultado con bytes y con flujo
- **DADO** (GIVEN) un PDF generado de 1 página con el texto `"Factura F-2026/001"`
- **CUANDO** (WHEN) se procesa una vez como `byte[]` y otra como `InputStream` con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) ambos resultados son `Processed` con el mismo texto y el mismo origen en la página 1
- **Y** el `InputStream` sigue abierto tras el procesamiento

#### Scenario: La extensión no cuenta
- **DADO** (GIVEN) un PDF generado válido de 1 página con el texto `"Albarán ALB-0457"`
- **CUANDO** (WHEN) se procesa con el nombre `"documento.txt"`
- **ENTONCES** (THEN) el resultado es `Processed` y `metadata.fileName` es `"documento.txt"`

#### Scenario: Contenido nulo
- **DADO** (GIVEN) un procesador de PDF
- **CUANDO** (WHEN) se procesa un contenido `byte[]` nulo con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la llamada falla con un error de argumento inválido

### Requirement: Resultado tipado del procesamiento
El procesamiento DEBE (MUST) devolver un resultado que es o bien `Processed`, con el documento procesado, o bien
`Rejected`, con un código de rechazo (`TOO_LARGE`, `NOT_A_PDF`, `ENCRYPTED`, `UNREADABLE`, `NO_PAGES`,
`TOO_MANY_PAGES`) y un mensaje en español no vacío. Un fichero no aceptable NO DEBE producir una excepción.

#### Scenario: Rechazo como resultado
- **DADO** (GIVEN) los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00`
- **CUANDO** (WHEN) se procesan
- **ENTONCES** (THEN) no se lanza ninguna excepción
- **Y** el resultado es `Rejected` con código `NOT_A_PDF` y un mensaje no vacío

### Requirement: Tamaño máximo del fichero
Un fichero de más de `max-file-size` bytes (por defecto 10 MiB, 10 485 760 bytes) DEBE (MUST) rechazarse con
`TOO_LARGE` antes de analizarse con PDFBox. Un fichero de exactamente el máximo NO DEBE rechazarse por tamaño. Con
`InputStream` se DEBEN leer como máximo `max-file-size + 1` bytes.

#### Scenario: Un byte por encima del máximo
- **DADO** (GIVEN) un contenido de 10 485 761 bytes que empieza por `%PDF-`
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado es `Rejected` con código `TOO_LARGE`

#### Scenario: Exactamente el máximo
- **DADO** (GIVEN) un contenido de exactamente 10 485 760 bytes formado por `%PDF-1.7\n` y relleno de bytes `0x00`
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado no es `TOO_LARGE`
- **Y** el resultado es `Rejected` con código `UNREADABLE`

#### Scenario: Flujo grande leído solo hasta el límite
- **DADO** (GIVEN) `max-file-size` de 1 024 bytes y un `InputStream` de 5 000 bytes que empieza por `%PDF-`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `TOO_LARGE`
- **Y** del flujo se han leído como máximo 1 025 bytes

### Requirement: Firma PDF obligatoria
El contenido DEBE (MUST) empezar exactamente por los 5 bytes ASCII `%PDF-`; si no, se rechaza con `NOT_A_PDF` sin
analizarlo con PDFBox. Un contenido vacío o de menos de 5 bytes DEBE rechazarse con `NOT_A_PDF`.

#### Scenario: Fichero ZIP con extensión pdf
- **DADO** (GIVEN) un contenido que empieza por `"PK"` con el nombre `"factura.pdf"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NOT_A_PDF`

#### Scenario: Fichero vacío
- **DADO** (GIVEN) un contenido de 0 bytes
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NOT_A_PDF`

#### Scenario: Firma incompleta
- **DADO** (GIVEN) el contenido de 4 bytes `"%PDF"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NOT_A_PDF`

#### Scenario: Firma precedida de espacio
- **DADO** (GIVEN) los bytes de un PDF generado válido precedidos de un espacio `" "`
- **CUANDO** (WHEN) se procesan
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NOT_A_PDF`

### Requirement: PDF que exigen contraseña
Un PDF que no puede abrirse sin contraseña de usuario DEBE (MUST) rechazarse con `ENCRYPTED`, sin intentar
descifrarlo. Un PDF cifrado solo con contraseña de propietario (contraseña de usuario vacía) NO DEBE rechazarse y se
procesa como cualquier otro.

#### Scenario: Contraseña de usuario
- **DADO** (GIVEN) un PDF generado de 1 página con el texto `"Factura F-2026/001"` cifrado con contraseña de usuario `"secreta"` y de propietario `"propietario"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `ENCRYPTED`

#### Scenario: Solo contraseña de propietario
- **DADO** (GIVEN) un PDF generado de 1 página con el texto `"Factura F-2026/001"` cifrado con contraseña de usuario vacía y de propietario `"propietario"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Processed`, la página 1 es `NATIVE` y su texto contiene `"Factura F-2026/001"`

### Requirement: PDF ilegible
Un contenido que empieza por `%PDF-` pero que PDFBox no consigue abrir, o cuyo texto nativo no se puede extraer,
DEBE (MUST) rechazarse con `UNREADABLE`. NO DEBE propagarse la excepción del parser.

#### Scenario: PDF truncado
- **DADO** (GIVEN) los primeros 64 bytes de un PDF generado válido de 1 página
- **CUANDO** (WHEN) se procesan
- **ENTONCES** (THEN) el resultado es `Rejected` con código `UNREADABLE`

#### Scenario: Cabecera seguida de basura
- **DADO** (GIVEN) el contenido `"%PDF-1.7\n"` seguido de 1 000 bytes `0x00`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `UNREADABLE`

### Requirement: Número de páginas
Un PDF sin páginas DEBE (MUST) rechazarse con `NO_PAGES`, y uno con más de `max-pages` páginas (por defecto 50) con
`TOO_MANY_PAGES`. Ambas comprobaciones DEBEN hacerse antes de extraer texto, y un documento rechazado NO DEBE
enviar ninguna página a OCR.

#### Scenario: Cero páginas
- **DADO** (GIVEN) un PDF generado sin ninguna página
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NO_PAGES`

#### Scenario: Una página por encima del máximo
- **DADO** (GIVEN) un PDF generado de 51 páginas en blanco y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado es `Rejected` con código `TOO_MANY_PAGES`
- **Y** el OCR falso no ha recibido ninguna página

#### Scenario: Exactamente el máximo de páginas
- **DADO** (GIVEN) un PDF generado de 50 páginas con el texto `"Página de prueba nº <n>"` en cada página `n`
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado es `Processed` con 50 páginas, todas `NATIVE`

### Requirement: Orden de las comprobaciones
Las comprobaciones DEBEN (MUST) aplicarse en este orden y devolver el primer rechazo: tamaño (`TOO_LARGE`), firma
(`NOT_A_PDF`), apertura (`ENCRYPTED` o `UNREADABLE`) y número de páginas (`NO_PAGES` o `TOO_MANY_PAGES`).

#### Scenario: Grande y además no PDF
- **DADO** (GIVEN) un contenido de 11 000 000 bytes que empieza por `"PK"`
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado es `Rejected` con código `TOO_LARGE`

#### Scenario: Cifrado y además con demasiadas páginas
- **DADO** (GIVEN) un PDF generado de 51 páginas cifrado con contraseña de usuario `"secreta"`
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado es `Rejected` con código `ENCRYPTED`

### Requirement: Texto nativo por página
Un PDF aceptado DEBE (MUST) producir una página procesada por cada página del documento, numeradas desde 1 y en el
orden del documento. Una página con texto útil DEBE tener origen `NATIVE` y el texto extraído por PDFBox, con los
finales de línea normalizados a `"\n"` y sin otros recortes.

#### Scenario: Factura de dos páginas con texto nativo
- **DADO** (GIVEN) un PDF generado de 2 páginas con `"Factura F-2026/001"` en la página 1 y `"TOTAL 181,50"` en la página 2, y un OCR falso
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Processed` y `pageTexts()` tiene exactamente las claves `1` y `2`, en ese orden
- **Y** el texto de la página 1 contiene `"Factura F-2026/001"` y el de la página 2 contiene `"TOTAL 181,50"`
- **Y** las dos páginas tienen origen `NATIVE` y `ocrDpi` `null`

#### Scenario: Caracteres españoles conservados
- **DADO** (GIVEN) un PDF generado de 1 página con el texto `"Albarán nº ALB-0457 - Cañerías Peña"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el texto de la página 1 contiene `"Albarán nº ALB-0457 - Cañerías Peña"`

#### Scenario: Varias líneas
- **DADO** (GIVEN) un PDF generado de 1 página con la línea `"Base imponible 150,00"` y, debajo, la línea `"IVA 21% 31,50"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el texto de la página 1 contiene `"Base imponible 150,00\nIVA 21% 31,50"`
- **Y** no contiene el carácter `"\r"`

### Requirement: Detección de páginas sin texto útil
Una página DEBE (MUST) considerarse sin texto útil si su texto nativo tiene menos de `min-native-chars` caracteres no
blancos (por defecto 10). Cuentan como blancos los caracteres de `Character.isWhitespace`, U+00A0 y U+202F. Solo las
páginas sin texto útil DEBEN enviarse a OCR.

#### Scenario: Exactamente el umbral
- **DADO** (GIVEN) un PDF generado de 1 página con el texto `"ABCDE 12345"` (10 caracteres no blancos) y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) la página 1 es `NATIVE` y el OCR falso no ha recibido ninguna página

#### Scenario: Un carácter por debajo del umbral
- **DADO** (GIVEN) un PDF generado de 1 página con el texto `"ABCD 12345"` (9 caracteres no blancos) y un OCR falso que devuelve `"ABCD 12345 TOTAL"`
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el OCR falso ha recibido la página 1
- **Y** la página 1 es `OCR` con el texto `"ABCD 12345 TOTAL"`

#### Scenario: Espacios duros no cuentan
- **DADO** (GIVEN) una página cuyo texto nativo es `"Pág.\u00A01\u202F \t\n"` (escapes Java: U+00A0 espacio duro y U+202F espacio fino de no separación)
- **CUANDO** (WHEN) se cuentan sus caracteres no blancos
- **ENTONCES** (THEN) el resultado es 5 y la página no tiene texto útil

#### Scenario: Umbral configurado
- **DADO** (GIVEN) `min-native-chars` igual a 3, un PDF generado de 1 página con el texto `"Pág. 1"` y un OCR falso
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la página 1 es `NATIVE` y el OCR falso no ha recibido ninguna página

### Requirement: OCR de las páginas sin texto útil
Cada página sin texto útil DEBE (MUST) renderizarse en gris al DPI efectivo (el de `ocr.dpi`, por defecto 300, salvo
que el límite de píxeles lo reduzca) y enviarse al puerto `OcrEngine` como `OcrRequest(pageNumber, image, dpi)`. Si
el OCR devuelve texto con algún carácter no blanco, la página DEBE ser `OCR` con ese texto, que sustituye al nativo
residual. Las páginas con texto útil NO DEBEN renderizarse.

#### Scenario: Página escaneada entre páginas nativas
- **DADO** (GIVEN) un PDF generado de 3 páginas: la 1 con texto `"Factura F-2026/001"`, la 2 con solo una imagen de `"TOTAL 181,50"` y la 3 con texto `"Gracias por su confianza"`; y un OCR falso que devuelve `"TOTAL 181,50"` para la página 2
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el OCR falso ha recibido una única petición, con `pageNumber` `2`
- **Y** los orígenes son `{1: NATIVE, 2: OCR, 3: NATIVE}` y el texto de la página 2 es `"TOTAL 181,50"`

#### Scenario: El texto del OCR sustituye al residual
- **DADO** (GIVEN) un PDF generado de 1 página con el texto nativo `"Pág. 1"` y una imagen, y un OCR falso que devuelve `"Pág. 1\nTOTAL 181,50"` para la página 1
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la página 1 es `OCR` y su texto es `"Pág. 1\nTOTAL 181,50"`

### Requirement: Límite de tamaño de la imagen renderizada
Antes de renderizar se DEBE (MUST) calcular `ancho_pt × alto_pt × (dpi / 72)²`. Si supera `ocr.max-image-pixels`
(por defecto 40 000 000), el DPI efectivo DEBE ser `floor(72 × sqrt(max / (ancho_pt × alto_pt)))`. Si ese DPI es
menor que 150, la página NO DEBE renderizarse ni enviarse al OCR: queda `EMPTY`, con texto `""` y un aviso
`OCR_PAGE_TOO_LARGE` con su número de página.

#### Scenario: Página A4 al DPI configurado
- **DADO** (GIVEN) un PDF generado de 1 página de 595 × 842 puntos con solo una imagen y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el OCR falso recibe una petición con `dpi` `300` y una imagen de 2 479 ± 1 píxeles de ancho y 3 508 ± 1 píxeles de alto
- **Y** la página 1 tiene `ocrDpi` `300`

#### Scenario: Página grande con DPI reducido
- **DADO** (GIVEN) un PDF generado de 1 página A1 de 1 684 × 2 384 puntos con solo una imagen (69 698 889 píxeles a 300 DPI) y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el OCR falso recibe una petición con `dpi` `227` y una imagen de 5 309 ± 1 × 7 516 ± 1 píxeles
- **Y** la imagen tiene como máximo 40 000 000 píxeles y no hay ningún aviso `OCR_PAGE_TOO_LARGE`
- **Y** la página 1 tiene `ocrDpi` `227`

#### Scenario: Página demasiado grande
- **DADO** (GIVEN) un PDF generado de 2 páginas: la 1 con texto `"Factura F-2026/001"` y la 2 de 14 400 × 14 400 puntos con solo una imagen (900 000 000 píxeles a 150 DPI); y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) el resultado es `Processed`, el OCR falso no ha recibido ninguna petición y la página 2 es `EMPTY` con texto `""`
- **Y** hay un único aviso, con código `OCR_PAGE_TOO_LARGE` y página `2`, y `metadata.ocrPages` es `[2]`
- **Y** las dos páginas tienen `ocrDpi` `null`

#### Scenario: Límite configurado
- **DADO** (GIVEN) `ocr.max-image-pixels` igual a 1 000 000 y un PDF generado de 1 página de 595 × 842 puntos con solo una imagen
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la página 1 es `EMPTY` con aviso `OCR_PAGE_TOO_LARGE`, porque el DPI efectivo sería `101`, menor que 150

### Requirement: Decodificación de escaneos JBIG2
El backend DEBE (MUST) incluir un decodificador de imágenes JBIG2 registrado en `ImageIO` (`org.apache.pdfbox:jbig2-imageio`) para que PDFBox pueda renderizar páginas escaneadas comprimidas con JBIG2.

#### Scenario: Lector JBIG2 registrado
- **DADO** (GIVEN) el classpath de ejecución del backend
- **CUANDO** (WHEN) se piden a `ImageIO` los lectores del formato `"jbig2"`
- **ENTONCES** (THEN) hay al menos uno

### Requirement: Fallo del OCR no interrumpe el procesamiento
Si el OCR de una página no está disponible, falla, agota el tiempo, lanza una excepción, devuelve texto en blanco o la
página no se puede renderizar, esa página DEBE (MUST) quedar con origen `EMPTY`, texto `""` y un aviso con su número
de página; el resto del documento DEBE procesarse y el resultado DEBE ser `Processed`.

#### Scenario: OCR no disponible
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada y un OCR falso que devuelve el estado `UNAVAILABLE` con el detalle `"tesseract no encontrado"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Processed`, los orígenes son `{1: NATIVE, 2: EMPTY, 3: NATIVE}` y el texto de la página 2 es `""`
- **Y** hay un único aviso, con código `OCR_UNAVAILABLE`, página `2` y un mensaje que contiene `"tesseract no encontrado"`

#### Scenario: OCR falla o agota el tiempo
- **DADO** (GIVEN) un PDF generado de 1 página escaneada y un OCR falso que devuelve el estado `FAILED` (o `TIMEOUT`)
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la página 1 es `EMPTY` con texto `""`
- **Y** hay un aviso con código `OCR_FAILED` (o `OCR_TIMEOUT`) y página `1`

#### Scenario: El OCR lanza una excepción
- **DADO** (GIVEN) un PDF generado de 2 páginas escaneadas y un OCR falso que lanza `IllegalStateException` en la página 1 y devuelve `"TOTAL 181,50"` en la página 2
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Processed`, la página 1 es `EMPTY` con aviso `OCR_FAILED` y la página 2 es `OCR` con texto `"TOTAL 181,50"`

#### Scenario: El renderizado falla
- **DADO** (GIVEN) un PDF generado de 2 páginas escaneadas, un renderizador sustituto que lanza `IOException` al renderizar la página 1 y renderiza normalmente la página 2, y un OCR falso que devuelve `"TOTAL 181,50"` para la página 2
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Processed`, la página 1 es `EMPTY` con texto `""` y `ocrDpi` `null`, y la página 2 es `OCR` con texto `"TOTAL 181,50"`
- **Y** hay un único aviso, con código `OCR_FAILED` y página `1`, y el OCR falso solo ha recibido la petición de la página 2

#### Scenario: OCR sin texto
- **DADO** (GIVEN) un PDF generado de 1 página escaneada y un OCR falso que devuelve `SUCCESS` con el texto `" \n\t"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la página 1 es `EMPTY` con texto `""` y hay un aviso `OCR_NO_TEXT` con página `1`

### Requirement: Documento sin texto
Si todas las páginas de un documento procesado quedan con origen `EMPTY`, el resultado DEBE (MUST) seguir siendo
`Processed` e incluir, después de los avisos por página, un aviso `NO_TEXT_IN_DOCUMENT` sin número de página. Si al
menos una página tiene texto, ese aviso NO DEBE aparecer.

#### Scenario: Todas las páginas vacías
- **DADO** (GIVEN) un PDF generado de 2 páginas en blanco y un OCR falso que devuelve `UNAVAILABLE`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Processed` con `pageTexts()` igual a `{1: "", 2: ""}`
- **Y** los avisos son, en orden, `OCR_UNAVAILABLE` (página 1), `OCR_UNAVAILABLE` (página 2) y `NO_TEXT_IN_DOCUMENT` (sin página)

#### Scenario: Una página con texto basta
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada y un OCR falso que devuelve `UNAVAILABLE`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) no hay ningún aviso `NO_TEXT_IN_DOCUMENT`

### Requirement: Metadatos del procesamiento
Un documento procesado DEBE (MUST) incluir el nombre de fichero recibido, el tamaño en bytes, el número de páginas,
la lista ordenada de páginas enviadas a OCR (con resultado o sin él) y la duración total del procesamiento (no
negativa).

#### Scenario: Metadatos con una página escaneada
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada, de `S` bytes, con el nombre `"factura.pdf"`, y un OCR falso que devuelve `UNAVAILABLE`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) `metadata` tiene `fileName` `"factura.pdf"`, `sizeBytes` `S`, `pageCount` `3` y `ocrPages` `[2]`
- **Y** `duration` es mayor o igual que cero

#### Scenario: Sin páginas escaneadas
- **DADO** (GIVEN) el PDF generado de 2 páginas con texto nativo y el nombre `null`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) `metadata.ocrPages` es una lista vacía y `metadata.fileName` es `null`

### Requirement: Compatibilidad con el contrato del extractor
El texto por página de un documento procesado DEBE (MUST) ser un mapa inmutable de número de página (desde 1) a texto
no nulo, con una entrada por página y en orden, que cumpla las precondiciones de `DocumentExtractor` sin
transformarlo. El contrato de `DocumentExtractor` NO DEBE cambiar.

#### Scenario: El mapa pasa las precondiciones del extractor
- **DADO** (GIVEN) el resultado de procesar el PDF de 3 páginas con la página 2 escaneada y un OCR falso que devuelve `UNAVAILABLE`
- **CUANDO** (WHEN) se comprueba `DocumentExtractor.checkRequest(INVOICE, pageTexts())`
- **ENTONCES** (THEN) la comprobación no lanza ninguna excepción

#### Scenario: Todas las páginas vacías pasan las precondiciones
- **DADO** (GIVEN) el resultado de procesar un PDF generado de 2 páginas en blanco con un OCR falso que devuelve `UNAVAILABLE`, cuyo `pageTexts()` es `{1: "", 2: ""}`
- **CUANDO** (WHEN) se comprueba `DocumentExtractor.checkRequest(INVOICE, pageTexts())`
- **ENTONCES** (THEN) la comprobación no lanza ninguna excepción

#### Scenario: Mapa inmutable
- **DADO** (GIVEN) el `pageTexts()` de un documento procesado de 2 páginas
- **CUANDO** (WHEN) se intenta añadir la entrada `{3: "x"}`
- **ENTONCES** (THEN) la operación falla con `UnsupportedOperationException`

### Requirement: Adaptador de OCR con Tesseract
El adaptador real de `OcrEngine` DEBE (MUST) invocar el binario sin shell con los argumentos `<png temporal>`,
`stdout`, `-l <idioma>` y `--dpi <dpi efectivo>`, con un entorno mínimo sin secretos y un tiempo máximo; DEBE
devolver `SUCCESS`, `UNAVAILABLE`, `FAILED` o `TIMEOUT` sin lanzar excepciones, matar el proceso si vence el tiempo y
borrar sus ficheros temporales en todos los casos.

#### Scenario: Binario inexistente
- **DADO** (GIVEN) el adaptador configurado con `tesseract-path` `"/ruta/inexistente/tesseract"` y un directorio de trabajo vacío
- **CUANDO** (WHEN) reconoce la página 1, una imagen de 100 × 100 píxeles a 300 DPI
- **ENTONCES** (THEN) devuelve el estado `UNAVAILABLE` con texto `""`
- **Y** el directorio de trabajo queda vacío

#### Scenario: Binario que termina bien
- **DADO** (GIVEN) el adaptador con la configuración por defecto salvo `tesseract-path`, que apunta a un script ejecutable que vuelca sus argumentos a un fichero de un `@TempDir` distinto del directorio de trabajo, escribe `"TOTAL 181,50"` en la salida estándar y sale con código 0
- **CUANDO** (WHEN) reconoce la página 1 con `dpi` `227`
- **ENTONCES** (THEN) devuelve `SUCCESS` con un texto que contiene `"TOTAL 181,50"`
- **Y** el script ha recibido exactamente 6 argumentos: la ruta de un fichero `.png` dentro del directorio de trabajo, `"stdout"`, `"-l"`, `"spa"`, `"--dpi"` y `"227"`
- **Y** el directorio de trabajo queda vacío

#### Scenario: Entorno del proceso sin secretos
- **DADO** (GIVEN) el adaptador creado con el entorno padre `{PATH: "/usr/bin:/bin", HOME: "/home/prueba", ANTHROPIC_API_KEY: "sk-prueba", DB_PASSWORD: "secreto"}` y un script que vuelca su entorno a un fichero de un `@TempDir` distinto del directorio de trabajo
- **CUANDO** (WHEN) reconoce una imagen
- **ENTONCES** (THEN) el entorno volcado contiene `PATH=/usr/bin:/bin`, `HOME=/home/prueba`, `LANG=C.UTF-8` y `OMP_THREAD_LIMIT=1`
- **Y** no contiene `ANTHROPIC_API_KEY` ni `DB_PASSWORD`

#### Scenario: Binario que falla
- **DADO** (GIVEN) el adaptador configurado con un script que escribe en la salida de error `"Failed loading language 'spa'"` seguido, sin separador, de 2 000 caracteres `"x"`, y sale con código 1
- **CUANDO** (WHEN) reconoce una imagen
- **ENTONCES** (THEN) devuelve `FAILED` con un detalle que contiene `"Failed loading language 'spa'"`
- **Y** el detalle no contiene ninguna secuencia de más de 500 caracteres `"x"` consecutivos
- **Y** el directorio de trabajo queda vacío

#### Scenario: Binario que agota el tiempo
- **DADO** (GIVEN) el adaptador configurado con `timeout` de 1 segundo y un script que escribe su PID (`$$`) en un fichero y ejecuta `exec sleep 10`
- **CUANDO** (WHEN) reconoce una imagen
- **ENTONCES** (THEN) devuelve `TIMEOUT` en menos de 5 segundos
- **Y** `ProcessHandle.of(pid)` está vacío o el proceso no está vivo, y el directorio de trabajo queda vacío

#### Scenario: Tesseract real reconoce una página escaneada
- **DADO** (GIVEN) Tesseract instalado con el idioma `spa` y un PDF generado de 1 página con solo una imagen del texto `"TOTAL 181,50"` en letra de 48 píxeles
- **CUANDO** (WHEN) se procesa con el adaptador real y la configuración por defecto
- **ENTONCES** (THEN) la página 1 es `OCR` y su texto contiene `"181,50"`

#### Scenario: Tesseract real ausente
- **DADO** (GIVEN) el helper de test `TesseractAvailability.check(String tesseractPath)`
- **CUANDO** (WHEN) se invoca con `"/ruta/inexistente/tesseract"` desde un test sin la etiqueta `ocr`
- **ENTONCES** (THEN) lanza `TestAbortedException` con un mensaje que contiene `"tesseract-ocr"` y `"tesseract-ocr-spa"`

### Requirement: Configuración del procesamiento
`docintel.processing` DEBE (MUST) tener por defecto `max-file-size` 10MB, `max-pages` 50, `min-native-chars` 10,
`ocr.dpi` 300, `ocr.max-image-pixels` 40000000, `ocr.language` `spa`, `ocr.tesseract-path` `tesseract`,
`ocr.timeout` 60s y `ocr.work-dir` igual a `java.io.tmpdir`. Los valores fuera de rango (tabla del diseño), un
idioma que no cumpla `^[A-Za-z0-9_]+(\+[A-Za-z0-9_]+)*$` o un directorio inexistente DEBEN rechazarse al construirla.

#### Scenario: Valores por defecto
- **DADO** (GIVEN) un contexto de Spring sin ninguna propiedad `docintel.processing.*`
- **CUANDO** (WHEN) arranca
- **ENTONCES** (THEN) `ProcessingProperties` tiene `maxFileSizeBytes` 10 485 760, `maxPages` 50, `minNativeChars` 10, `dpi` 300, `maxImagePixels` 40 000 000, `language` `"spa"`, `tesseractPath` `"tesseract"`, `timeout` 60 segundos y `workDir` igual a `Path.of(System.getProperty("java.io.tmpdir"))`
- **Y** existen los beans `PdfTextExtractor` y `OcrEngine`

#### Scenario: Valores sobrescritos
- **DADO** (GIVEN) las propiedades `docintel.processing.max-pages=5`, `docintel.processing.max-file-size=100MB` y `docintel.processing.ocr.language=spa+eng`
- **CUANDO** (WHEN) arranca el contexto
- **ENTONCES** (THEN) `ProcessingProperties` tiene `maxPages` 5, `maxFileSizeBytes` 104 857 600 y `language` `"spa+eng"`

#### Scenario: Valores no válidos
- **DADO** (GIVEN) cada uno de estos valores por separado: `max-file-size` 0 bytes, `max-file-size` 104 857 601 bytes, `max-pages` `0`, `min-native-chars` `0`, `ocr.dpi` `149`, `ocr.dpi` `601`, `ocr.max-image-pixels` `0`, `ocr.max-image-pixels` `-1`, `ocr.timeout` `0s`, `ocr.language` `"spa; rm -rf /"`, `ocr.language` `""`, `ocr.tesseract-path` `"   "` y `ocr.work-dir` `"/ruta/inexistente"`
- **CUANDO** (WHEN) se construye `ProcessingProperties` sin Spring
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en todos los casos

#### Scenario: Valor no válido con Spring
- **DADO** (GIVEN) la propiedad `docintel.processing.max-pages=0`
- **CUANDO** (WHEN) arranca el contexto
- **ENTONCES** (THEN) el contexto no arranca y la causa es un error de argumento inválido

### Requirement: Independencia del módulo de procesamiento
Las clases de `processing` NO DEBEN (MUST NOT) depender de `extraction`, `validation` ni de ningún SDK de LLM;
`extraction` y `validation` NO DEBEN depender de `processing`; y ninguna clase fuera de `processing` DEBE depender de
PDFBox (`org.apache.pdfbox..`).

#### Scenario: Reglas de arquitectura del módulo
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) ninguna clase de `com.docintel.processing..` depende de `com.docintel.extraction..`, `com.docintel.validation..` ni `com.anthropic..`
- **Y** ninguna clase de `com.docintel.extraction..` ni de `com.docintel.validation..` depende de `com.docintel.processing..`
- **Y** ninguna clase fuera de `com.docintel.processing..` depende de `org.apache.pdfbox..`

### Requirement: Tests del procesamiento sin servicios externos
Los PDF de prueba DEBEN (MUST) generarse en los propios tests, sin documentos reales. El build por defecto NO DEBE
ejecutar Tesseract real ni llamar a un LLM; los tests con Tesseract real llevan la etiqueta `ocr` y solo se ejecutan
con el perfil Maven `ocr`.

#### Scenario: Build por defecto sin Tesseract ni LLM
- **DADO** (GIVEN) las dependencias de Maven ya descargadas y la variable `ANTHROPIC_API_KEY` sin definir
- **CUANDO** (WHEN) se ejecuta `./mvnw -o verify` desde `backend/`
- **ENTONCES** (THEN) el build termina en verde
- **Y** en `target/surefire-reports` no aparece ninguna clase de test con la etiqueta `ocr`

#### Scenario: Perfil de OCR
- **DADO** (GIVEN) Tesseract instalado con el idioma `spa`
- **CUANDO** (WHEN) se ejecuta `./mvnw -Pocr verify` desde `backend/`
- **ENTONCES** (THEN) se ejecutan también los tests con la etiqueta `ocr` y todos pasan, sin ninguno saltado

#### Scenario: Sin PDF reales en el repositorio
- **DADO** (GIVEN) el árbol de `backend/src`
- **CUANDO** (WHEN) se buscan ficheros con extensión `.pdf`
- **ENTONCES** (THEN) no hay ninguno

### Requirement: Argumentos de los avisos
Cada aviso DEBE (MUST) llevar `args`: `[página]` en los `OCR_*`, `[página, max-image-pixels, 150]` en
`OCR_PAGE_TOO_LARGE` y `[]` en `NO_TEXT_IN_DOCUMENT`, como enteros en decimal sin separadores. Cada `WarningCode`
declara su número de argumentos y el aviso rechaza otra lista. `args` NO DEBE llevar el detalle del OCR ni de una
excepción, que sigue solo en `message`.

#### Scenario: Aviso de OCR con su página
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada y un OCR falso que devuelve el estado `UNAVAILABLE` con el detalle `"tesseract no encontrado"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) hay un único aviso, con código `OCR_UNAVAILABLE`, página `2` y argumentos `["2"]`
- **Y** su `message` sigue conteniendo `"tesseract no encontrado"`

#### Scenario: Fallo del OCR por excepción
- **DADO** (GIVEN) un PDF generado de 2 páginas escaneadas y un OCR falso que lanza `IllegalStateException("fallo del motor")` en la página 1 y devuelve `"TOTAL 181,50"` en la página 2
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) hay un único aviso, con código `OCR_FAILED`, página `1` y argumentos exactamente `["1"]`
- **Y** ningún argumento contiene `"IllegalStateException"` ni `"fallo del motor"`

#### Scenario: Página demasiado grande con sus límites
- **DADO** (GIVEN) un PDF generado de 2 páginas: la 1 con texto `"Factura F-2026/001"` y la 2 de 14 400 × 14 400 puntos con solo una imagen; y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) hay un único aviso, con código `OCR_PAGE_TOO_LARGE`, página `2` y argumentos `["2", "40000000", "150"]`

#### Scenario: Documento sin texto
- **DADO** (GIVEN) un PDF generado de 2 páginas en blanco y un OCR falso que devuelve `UNAVAILABLE`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) los argumentos de los avisos son, en orden, `["1"]` (`OCR_UNAVAILABLE`), `["2"]` (`OCR_UNAVAILABLE`) y `[]` (`NO_TEXT_IN_DOCUMENT`)

#### Scenario: Número de argumentos por código
- **DADO** (GIVEN) el enumerado `WarningCode`
- **CUANDO** (WHEN) se consulta `argumentCount()` de cada valor
- **ENTONCES** (THEN) es 1 para `OCR_UNAVAILABLE`, `OCR_FAILED`, `OCR_TIMEOUT` y `OCR_NO_TEXT`, 3 para `OCR_PAGE_TOO_LARGE` y 0 para `NO_TEXT_IN_DOCUMENT`

#### Scenario: Argumentos no válidos
- **DADO** (GIVEN) el código `OCR_FAILED` con página `3` y el mensaje `"El OCR falló en la página 3"`
- **CUANDO** (WHEN) se intenta construir el aviso, por separado, con argumentos `null`, `[]`, `["3", "x"]`, `[null]` y `["4"]`
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en todos los casos, también en `["4"]` porque el primer argumento no es la página

#### Scenario: Copia inmutable de los argumentos
- **DADO** (GIVEN) una lista mutable `["3"]`
- **CUANDO** (WHEN) se construye con ella un aviso `OCR_FAILED` de la página 3, después se cambia el elemento de la lista original a `"9"` y se intenta añadir un elemento a `args()`
- **ENTONCES** (THEN) `args()` sigue siendo `["3"]` y añadir falla con `UnsupportedOperationException`

### Requirement: Registro del detalle de los avisos
`PdfTextExtractor` DEBE (MUST) registrar cada aviso en una sola línea WARN en español con código, página y
detalle: el del OCR, recortado a 500 caracteres y con los saltos de línea cambiados por espacios, o el nombre simple
de la clase de la excepción capturada. NO DEBE registrar texto de las páginas, nombre del fichero, mensajes de las
excepciones que captura `PdfTextExtractor`, trazas ni secretos.

#### Scenario: Detalle del OCR en el log
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada, un OCR falso que devuelve `UNAVAILABLE` con el detalle `"tesseract no encontrado"` y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se procesa con el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) la salida capturada contiene una línea con `"OCR_UNAVAILABLE"`, `"página=2"` y `"tesseract no encontrado"`
- **Y** no contiene `"factura-cliente-secreto"`, `"Factura F-2026/001"` ni `"Gracias por su confianza"`

#### Scenario: Detalle largo recortado
- **DADO** (GIVEN) un PDF generado de 1 página escaneada, un OCR falso que devuelve `FAILED` con el detalle `"Failed loading language 'spa'"` seguido, sin separador, de 2 000 caracteres `"x"`, y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada contiene `"OCR_FAILED"` y `"Failed loading language 'spa'"`
- **Y** no contiene ninguna secuencia de más de 500 caracteres `"x"` consecutivos

#### Scenario: Excepción del OCR sin su mensaje
- **DADO** (GIVEN) un PDF generado de 1 página escaneada, un OCR falso que lanza `IllegalStateException("fallo con F-2026/001")` y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada contiene `"OCR_FAILED"` e `"IllegalStateException"`
- **Y** no contiene `"F-2026/001"` ni `"\tat "`

#### Scenario: Avisos sin página ni detalle
- **DADO** (GIVEN) un PDF generado de 2 páginas en blanco, un OCR falso que devuelve `UNAVAILABLE` sin detalle y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada tiene exactamente 3 líneas WARN de avisos del procesado: `OCR_UNAVAILABLE` con `"página=1"`, `OCR_UNAVAILABLE` con `"página=2"` y `NO_TEXT_IN_DOCUMENT`
- **Y** ninguna de las tres contiene `"detalle="` y la última no contiene `"página="`

#### Scenario: Detalle de varias líneas en una sola línea
- **DADO** (GIVEN) un PDF generado de 1 página escaneada, un OCR falso que devuelve `FAILED` con el detalle `"Error opening data file\nPlease make sure the TESSDATA_PREFIX\r\nis set"` y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada contiene, en una única línea, `"OCR_FAILED"` y `"Error opening data file Please make sure the TESSDATA_PREFIX is set"`
- **Y** la línea del aviso no contiene `"\r"` y ninguna otra línea de la salida contiene `"TESSDATA_PREFIX"`
