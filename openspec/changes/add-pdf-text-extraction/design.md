# Diseño: add-pdf-text-extraction

## Contexto

El módulo `com.docintel.processing` solo tiene su `package-info.java`. `DocumentExtractor.extract(type, pageTexts)`
y `QuoteSupportRule` esperan un `Map<Integer, String>` no vacío, con páginas desde 1 y sin valores nulos
(`DocumentExtractor.checkRequest`). Este cambio produce ese mapa a partir de los bytes de un PDF, sin tocar
`extraction` ni `validation`. Tesseract está disponible en el equipo de desarrollo (`/usr/bin/tesseract`), pero los
tests por defecto no dependen de él.

## Decisiones

### 1. API pública del módulo y paquetes

En `com.docintel.processing` (API pública):

- `PdfTextExtractor`: servicio sin dependencias de Spring. Métodos `process(byte[] content, String fileName)` y
  `process(InputStream content, String fileName)`, ambos devuelven `PdfProcessingOutcome`.
- `PdfProcessingOutcome`: interfaz sellada con dos records, `Processed(ProcessedDocument document)` y
  `Rejected(RejectionCode code, String message)`. La futura API traducirá cada `RejectionCode` a una respuesta HTTP.
- `RejectionCode`: `TOO_LARGE`, `NOT_A_PDF`, `ENCRYPTED`, `UNREADABLE`, `NO_PAGES`, `TOO_MANY_PAGES`.
- `ProcessedDocument`: `List<ProcessedPage> pages`, `List<ProcessingWarning> warnings`, `ProcessingMetadata metadata`
  y el método `Map<Integer, String> pageTexts()` (mapa inmutable con iteración en orden de página).
- `ProcessedPage(int number, String text, TextSource source, Integer ocrDpi)`; `TextSource`: `NATIVE`, `OCR`,
  `EMPTY`. `ocrDpi` es el DPI efectivo con el que la página se renderizó y se envió al OCR (lo haya reconocido o
  no); es `null` si la página no llegó a enviarse al OCR (`NATIVE`, `OCR_PAGE_TOO_LARGE` o fallo del renderizado).
  Sirve para explicar en la revisión y en la evaluación un OCR de peor calidad por DPI reducido.
- `ProcessingWarning(WarningCode code, Integer page, String message)`; `WarningCode`: `OCR_UNAVAILABLE`,
  `OCR_FAILED`, `OCR_TIMEOUT`, `OCR_NO_TEXT`, `OCR_PAGE_TOO_LARGE`, `NO_TEXT_IN_DOCUMENT` (este último con `page`
  nulo).
- `ProcessingMetadata(String fileName, long sizeBytes, int pageCount, List<Integer> ocrPages, Duration duration)`.
- `OcrEngine` (puerto): `OcrResult recognize(OcrRequest request)`, con
  `OcrRequest(int pageNumber, BufferedImage image, int dpi)` (página ≥ 1, imagen no nula, DPI efectivo con el que se
  renderizó). Se elige un record en lugar de varios parámetros porque el adaptador necesita los tres datos (la
  página para los mensajes, el DPI para `--dpi`) y así el puerto puede crecer sin romper implementaciones.
  `OcrResult` es un record con `OcrStatus status` (`SUCCESS`, `UNAVAILABLE`, `FAILED`, `TIMEOUT`), `String text`
  (no nulo; vacío si no es `SUCCESS`) y `String detail` (motivo legible, para el mensaje del aviso).
- `ProcessingProperties`: record puro con los límites y parámetros (decisión 8).

En `com.docintel.processing.internal`: el lector PDFBox, el detector de páginas sin texto útil, el cálculo del DPI
efectivo y el renderizado detrás de la interfaz `PageRenderer`, declarada `public` dentro de
`processing.internal` para que la usen el constructor de paquete de `PdfTextExtractor` y el falso de los tests
(ArchUnit impide usarla desde otros módulos)
(`BufferedImage render(PDDocument document, int pageIndex, int dpi) throws IOException`), con la implementación
`PdfBoxPageRenderer`. `PdfTextExtractor` tiene un constructor público `(ProcessingProperties, OcrEngine)` que usa
`PdfBoxPageRenderer` y un constructor de paquete `(ProcessingProperties, OcrEngine, PageRenderer)` para que los
tests de `com.docintel.processing` sustituyan el renderizador (por ejemplo, uno que lanza `IOException`); ningún
otro módulo ve `PageRenderer`. En `com.docintel.processing.ocr`: `TesseractCliOcrEngine` (adaptador real). En
`com.docintel.processing.config`: la configuración de Spring (decisión 8). El adaptador y la configuración se separan
de `internal` para que quede claro que son piezas intercambiables y para no violar la regla «nadie usa el
`internal` de otro módulo».

**Convención de nombres:** los códigos que forman parte de una API o de un proceso técnico (`RejectionCode`,
`WarningCode`, `TextSource`, `OcrStatus`) van en inglés, como `DocumentType`. `FindingCode` está en español por
herencia del primer cambio (`define-document-domain`) y no se toca. Los mensajes legibles van en español.

*Alternativa descartada:* lanzar excepciones tipadas (`PdfRejectedException`) para los rechazos. Un fichero no válido
es un resultado esperado, no un error del programa; el resultado sellado obliga al llamante a tratar los dos casos
con un `switch` exhaustivo. Las excepciones quedan para errores de programación: `content` nulo →
`IllegalArgumentException`; error de E/S al leer el `InputStream` → `UncheckedIOException` (es un fallo del canal,
no del fichero, y la futura API lo tratará como error interno).

### 2. Orden de las comprobaciones y lectura acotada

1. **Tamaño** (`TOO_LARGE`): con `byte[]` se mira la longitud; con `InputStream` se leen como máximo
   `maxFileSizeBytes + 1` bytes y, si se llega a ese byte extra, se rechaza sin leer el resto. El servicio no cierra
   el `InputStream`: lo cierra quien lo abrió.
2. **Firma** (`NOT_A_PDF`): los 5 primeros bytes deben ser exactamente `%PDF-` (ASCII). Un fichero vacío o de menos
   de 5 bytes es `NOT_A_PDF`. La especificación PDF tolera basura antes de la cabecera, pero la petición pide que el
   fichero empiece por la firma y es lo más simple de razonar.
3. **Carga con PDFBox** (`ENCRYPTED` / `UNREADABLE`): `Loader.loadPDF(byte[])`. `InvalidPasswordException` →
   `ENCRYPTED`; cualquier otra `IOException` o `RuntimeException` del parser → `UNREADABLE`.
4. **Páginas** (`NO_PAGES` / `TOO_MANY_PAGES`): 0 páginas → `NO_PAGES`; más de `maxPages` → `TOO_MANY_PAGES`. Se
   comprueba antes de extraer texto, así que un documento rechazado nunca llega al OCR.
5. Extracción de texto nativo y OCR de las páginas sin texto útil.

Se devuelve el primer rechazo que aplique en este orden. Tamaño y firma van antes de PDFBox para no parsear nunca un
fichero enorme o que no es PDF.

### 3. PDF cifrados

Se rechaza con `ENCRYPTED` todo PDF que exige contraseña de usuario para abrirse (PDFBox lanza
`InvalidPasswordException` al cargarlo con contraseña vacía). Un PDF cifrado solo con contraseña de propietario
(contraseña de usuario vacía, habitual en facturas generadas por software para impedir la edición) se abre sin
contraseña y **se procesa** con normalidad: rechazarlo dejaría fuera facturas legítimas. PDFBox 3 extrae el texto
sin aplicar los permisos del documento. Decisión confirmada por el usuario al aprobar la
spec.

### 4. Texto nativo

Para cada página `i` (1..n) se usa un `PDFTextStripper` con `setStartPage(i)`/`setEndPage(i)`,
`setSortByPosition(true)` (las facturas generadas por software suelen escribir los bloques fuera del orden de
lectura; ordenar por posición da líneas más parecidas a lo que se ve, que es lo que el LLM citará) y separador de
línea `"\n"`. El texto se guarda tal cual sale del extractor, salvo que los `"\r\n"` y `"\r"` se convierten en
`"\n"`. No se recorta ni se reduce espacio: `QuoteSupportRule` ya normaliza los blancos al comparar.

Si la extracción de texto de una página lanza una excepción después de cargar el documento, el documento completo se
rechaza como `UNREADABLE` (no se intenta OCR como plan B): es un caso raro, y procesar a medias un documento dañado
daría citas imposibles de respaldar.

### 5. Página sin texto útil

Un carácter es blanco si cumple `Character.isWhitespace` o es U+00A0 o U+202F. Es exactamente la noción de
`Spaces.isSpace` de `extraction.internal` (la que define «en blanco» desde `treat-blank-text-as-absent`); se
reimplementa en `processing.internal` porque un módulo no usa el `internal` de otro. Una página **no tiene texto
útil** si su texto nativo tiene menos de `minNativeChars` caracteres no blancos; por defecto **10**.

Por qué 10: una página escaneada suele dar 0 caracteres, o unos pocos de un pie añadido por el escáner o un número de
página (`"Pág. 1"`, 5 caracteres). Una página nativa de factura o albarán tiene cientos. Con 10, una página con solo
`"TOTAL 181,50"` (11 caracteres no blancos) sigue siendo nativa. El umbral se mantiene configurable para ajustarlo
con el dataset de evaluación.

### 6. OCR y origen de cada página

- Página con texto útil → `NATIVE`, con su texto nativo. **No** se renderiza ni pasa por OCR.
- Página sin texto útil → se calcula el DPI efectivo (decisión 7); si la página cabe, se renderiza con
  `PageRenderer` (en producción, `PDFRenderer.renderImageWithDPI(index, dpiEfectivo, ImageType.GRAY)`) y se envía a `OcrEngine` con
  `OcrRequest(número, imagen, dpiEfectivo)`. Se registra en `metadata.ocrPages` toda página sin texto útil, salga
  bien o mal (incluida la que es demasiado grande para renderizar).
  - `SUCCESS` con texto que tiene algún carácter no blanco → `OCR`, con el texto del OCR (con los finales de línea
    normalizados a `"\n"`). El texto del OCR **sustituye** al nativo residual: la imagen renderizada incluye también
    el texto nativo visible.
  - `SUCCESS` con texto en blanco → `EMPTY`, aviso `OCR_NO_TEXT`.
  - `UNAVAILABLE` / `FAILED` / `TIMEOUT` → `EMPTY`, aviso `OCR_UNAVAILABLE` / `OCR_FAILED` / `OCR_TIMEOUT`.
  - Página demasiado grande incluso al DPI mínimo → `EMPTY`, aviso `OCR_PAGE_TOO_LARGE`, sin renderizar ni llamar
    al OCR.
  - `IOException` o `RuntimeException` al renderizar, o `RuntimeException` del `OcrEngine` → `EMPTY`, aviso
    `OCR_FAILED`. **No** se captura `Error` (en particular `OutOfMemoryError`): tras un `Error` la JVM no está en un
    estado fiable y seguir procesando sería peor; la defensa es el límite previo de píxeles (decisión 7).
- Una página `EMPTY` tiene texto `""` (nunca `null`), así que el mapa sigue cumpliendo `checkRequest`.
- Si todas las páginas quedan `EMPTY`, se añade además el aviso `NO_TEXT_IN_DOCUMENT` (sin página). El documento no se
  rechaza (decisión confirmada por el usuario): qué hacer con él es de la orquestación futura, que **no** debe llamar al
  LLM con un documento sin texto (ver Pendientes).
- Los avisos se ordenan por página y, al final, los que no tienen página.
- Las páginas se procesan secuencialmente, una imagen en memoria cada vez.

### 7. Límite de memoria del renderizado

Antes de renderizar una página se calcula su tamaño en píxeles a partir de su `CropBox` en puntos, que es la caja
que usa `PDFRenderer` para dimensionar la imagen: `píxeles(dpi) = ancho_pt × alto_pt × (dpi / 72)²`. `UserUnit` no
se aplica, igual que no lo aplica `PDFRenderer`, para que el cálculo coincida con la imagen que se va a producir.

1. Si `píxeles(dpi configurado) ≤ maxImagePixels` → se usa el DPI configurado.
2. Si no, DPI efectivo = `floor(72 × sqrt(maxImagePixels / (ancho_pt × alto_pt)))`, un entero. Si es ≥ **150**
   (DPI mínimo fijo, el umbral por debajo del cual Tesseract pierde mucha precisión con texto de factura), se
   renderiza con ese DPI.
3. Si el DPI efectivo es < 150 → la página no se renderiza: `EMPTY` con aviso `OCR_PAGE_TOO_LARGE`.

Con `maxImagePixels` = 40 000 000 (defecto; una imagen en gris de ese tamaño ocupa unos 40 MB):

- A4 de 595 × 842 pt a 300 DPI → 8 697 743 píxeles → 300 DPI (2 479 × 3 508 píxeles).
- A1 de 1 684 × 2 384 pt a 300 DPI → 69 698 889 píxeles → DPI efectivo 227 (5 309 × 7 516 = 39 902 444 píxeles).
- 14 400 × 14 400 pt (el máximo que admite PDF) a 150 DPI → 900 000 000 píxeles → `OCR_PAGE_TOO_LARGE`.

Como el DPI mínimo es 150, `ocr.dpi` se restringe a 150..600 (en lugar de 72..600): un DPI configurado por debajo del
mínimo no tendría sentido. Bajar el DPI no genera aviso: la página sigue teniendo OCR y el DPI efectivo se pasa al
adaptador.

*Riesgo aceptado:* el límite acota la imagen de salida, no la memoria que PDFBox usa para decodificar las imágenes
incrustadas en la página. Una imagen incrustada maliciosa (bomba de descompresión, por ejemplo un JBIG2 o un flujo
Flate de dimensiones enormes) puede agotar memoria al renderizar. Lo mitiga en parte el límite de 10 MiB del
fichero; una defensa completa (inspeccionar dimensiones de cada `PDImageXObject` antes de renderizar) queda fuera.

### 8. Configuración

- `ProcessingProperties` (en `com.docintel.processing`, sin ninguna anotación ni tipo de Spring): record
  `(long maxFileSizeBytes, int maxPages, int minNativeChars, int dpi, long maxImagePixels, String language,
  String tesseractPath, Duration timeout, Path workDir)` con validación en el constructor compacto y un método
  `defaults()`.
- `ProcessingConfigurationProperties` (en `processing.config`): record de enlace anotado con
  `@ConfigurationProperties("docintel.processing")`, con tipos de Spring (`DataSize`) y valores por defecto con
  `@DefaultValue` en todas las propiedades salvo `ocr.work-dir`, que no lo tiene (su defecto depende del sistema).
  Se convierte a `ProcessingProperties` con un método `toProperties()`, que sustituye un `workDir` nulo por
  `Path.of(System.getProperty("java.io.tmpdir"))`; así la validación vive en un solo sitio y se prueba sin Spring.
- `ProcessingConfiguration` (en `processing.config`): `@Configuration` con
  `@EnableConfigurationProperties(ProcessingConfigurationProperties.class)` que declara los beans
  `ProcessingProperties`, `OcrEngine` (Tesseract CLI) y `PdfTextExtractor`.

| Propiedad | Defecto | Restricción |
|-----------|---------|-------------|
| `docintel.processing.max-file-size` | `10MB` (`DataSize`, 10 485 760 bytes) | > 0 y ≤ 100MB (104 857 600 bytes) |
| `docintel.processing.max-pages` | `50` | ≥ 1 |
| `docintel.processing.min-native-chars` | `10` | ≥ 1 |
| `docintel.processing.ocr.dpi` | `300` | 150..600 |
| `docintel.processing.ocr.max-image-pixels` | `40000000` | > 0 |
| `docintel.processing.ocr.language` | `spa` | patrón de la decisión 9 |
| `docintel.processing.ocr.tesseract-path` | `tesseract` | no en blanco |
| `docintel.processing.ocr.timeout` | `60s` | > 0 |
| `docintel.processing.ocr.work-dir` | valor de `java.io.tmpdir` | directorio existente |

El tope de 100MB evita que una mala configuración convierta el límite en inexistente: el PDF se carga entero en
memoria. Un valor no válido produce `IllegalArgumentException` al construir `ProcessingProperties`; con Spring, el
contexto no arranca.

### 9. Adaptador Tesseract: línea de comandos, no tess4j

`TesseractCliOcrEngine(ProcessingProperties properties, Map<String, String> parentEnvironment)` (el segundo
argumento es `System.getenv()` en producción y un mapa controlado en los tests) invoca el binario con
`ProcessBuilder`, **sin shell**, con la lista exacta de argumentos
`[tesseractPath, <png temporal>, "stdout", "-l", <idioma>, "--dpi", <dpi efectivo>]`:

1. Crea con `Files.createTempFile(workDir, "ocr-", …)` (nombre aleatorio; permisos `rw-------` mediante
   `PosixFilePermissions` cuando el sistema de ficheros es POSIX) el PNG de entrada y dos ficheros para la salida
   estándar y la de error, a los que redirige el proceso (así no hay bloqueos por tuberías llenas).
2. **Entorno mínimo:** vacía el entorno heredado (`environment().clear()`) y copia solo `PATH`, `HOME` y
   `TESSDATA_PREFIX` desde `parentEnvironment` si existen; fija `LANG=C.UTF-8` y `OMP_THREAD_LIMIT=1` (para que
   Tesseract no lance un hilo por núcleo en cada página). Ningún secreto del backend (`ANTHROPIC_API_KEY`,
   credenciales de base de datos) llega al proceso hijo.
3. Espera con `waitFor(timeout)`. Si vence: mata `process.descendants()` y el proceso con `destroyForcibly()`,
   espera como máximo 2 s más a que termine y devuelve `TIMEOUT`.
4. Código de salida 0 → `SUCCESS` con la salida estándar leída en UTF-8. Código distinto de 0 → `FAILED` con un
   extracto formado por los primeros 500 caracteres como máximo de la salida de error (por ejemplo, `Failed loading language 'spa'` si
   falta el paquete del idioma). Los mensajes incluyen el número de página de la petición.
5. `IOException` al arrancar el proceso (binario inexistente o sin permiso de ejecución) → `UNAVAILABLE`.
6. Borra todos sus ficheros temporales en un `finally`, en todos los casos.

El idioma se valida al construir la configuración con el patrón `^[A-Za-z0-9_]+(\+[A-Za-z0-9_]+)*$` (`spa`,
`spa+eng`), aunque sin shell no hay inyección posible: así un valor mal escrito falla al arrancar y no en cada
página.

*Por qué CLI:* no añade dependencias Java ni librerías nativas al classpath; en Docker basta con
`apt install tesseract-ocr tesseract-ocr-spa`; un fallo de Tesseract no puede tumbar la JVM (un proceso aparte que
muere solo afecta a esa página); el tiempo máximo se aplica de verdad matando el proceso; y se puede probar el
adaptador sin Tesseract usando scripts falsos como binario.

*Alternativa descartada: tess4j (JNA).* Exige que la versión de `libtesseract` del sistema case con la del wrapper,
carga código nativo dentro de la JVM (un fallo nativo tira el proceso entero), no permite cortar un reconocimiento
colgado y añade dependencias pesadas. El coste del arranque del proceso (decenas de ms) es despreciable frente al
reconocimiento de una página a 300 DPI (segundos).

### 10. Imágenes JBIG2

Se añade la dependencia `org.apache.pdfbox:jbig2-imageio` (versión estable comprobada en Maven Central en la tarea
1.1): registra en `ImageIO` un lector JBIG2 que PDFBox usa para renderizar los escaneos comprimidos con JBIG2, muy
habituales en escáneres de oficina. Sin ella, esas páginas se renderizarían en blanco y acabarían en `OCR_NO_TEXT`.
JPEG 2000 (`jai-imageio-jpeg2000`) queda fuera por su licencia, que hay que revisar antes de incluirla.

### 11. Tests y ejecución del OCR real

- **PDF generados:** una clase de apoyo de test (`TestPdfs`) crea con PDFBox los documentos: texto nativo con
  Helvetica estándar, página con solo una imagen de texto dibujado con Java2D (`LosslessFactory`), páginas de
  tamaño arbitrario (A4, A1, 14 400 × 14 400 pt), PDF cifrado con `StandardProtectionPolicy` (con y sin contraseña de
  usuario), documento de 0 páginas, de N páginas en blanco, y bytes corruptos o truncados. Ningún fichero PDF real en
  el repositorio. Surefire se ejecuta con `-Djava.awt.headless=true`.
- **Unitarios:** `PdfTextExtractor` con un `PageRenderer` falso cuando hay que provocar fallos de renderizado, y con un `FakeOcrEngine` que indexa sus respuestas por `pageNumber` (texto, estado
  o excepción) y registra cada `OcrRequest` recibido (página, tamaño de la imagen, DPI), para comprobar qué páginas
  se envían a OCR y con qué resolución.
- **Adaptador CLI sin Tesseract:** en Linux/macOS (`@EnabledOnOs`), con scripts ejecutables creados en `@TempDir`
  como `tesseract-path`: uno que vuelca sus argumentos y su entorno a ficheros de un `@TempDir` distinto del directorio de trabajo (para que
  la comprobación de que el directorio de trabajo queda vacío no se mezcle con el volcado) y escribe `TOTAL 181,50`, uno que
  escribe en la salida de error y sale con código 1, y uno que escribe `$$` en un fichero y hace `exec sleep 10`
  (para comprobar con `ProcessHandle.of(pid)` que el proceso ya no vive). Se comprueba además que el directorio de
  trabajo queda vacío.
- **Disponibilidad de Tesseract:** helper de test `TesseractAvailability.check(String tesseractPath)` que ejecuta
  `<tesseractPath> --list-langs` y llama a `Assumptions.assumeTrue(...)` con el mensaje «Tesseract con idioma spa no
  disponible en <ruta>: instala tesseract-ocr y tesseract-ocr-spa» si no arranca, termina con error o no lista
  `spa`. Los tests con Tesseract real lo invocan al empezar. Un test **sin** etiqueta `ocr` comprueba el propio
  helper con `"/ruta/inexistente/tesseract"` (lanza `TestAbortedException` con ese mensaje), de modo que este
  comportamiento se prueba en el build por defecto.
- **Integración con Tesseract real:** etiqueta JUnit `ocr`. El `pom.xml` define la propiedad `excludedGroups=ocr`
  (la que lee Surefire), de modo que `./mvnw verify` no los ejecuta. El perfil `ocr` la vacía:
  `./mvnw -Pocr verify` ejecuta todos los tests incluidos los de OCR, y `./mvnw -Pocr -Dgroups=ocr test` solo los de
  OCR. **Ojo:** `./mvnw -Dgroups=ocr test` sin `-Pocr` no ejecuta ningún test (incluye solo `ocr` y a la vez lo
  excluye); hay que usar siempre el perfil.
- **Build por defecto:** se comprueba que en `target/surefire-reports` no aparece ninguna clase de test etiquetada
  `ocr`.
- **Contrato con el extractor:** un test en el paquete raíz `com.docintel` (los tests no están sujetos a las reglas de
  ArchUnit) comprueba que `pageTexts()` de un documento procesado pasa `DocumentExtractor.checkRequest`, también
  cuando todas las páginas están vacías.

### 12. Reglas de arquitectura

Se añaden a `ArchitectureTest`: (a) ninguna clase de `processing` depende de `extraction` ni de `validation`;
(b) ninguna clase de `extraction` ni de `validation` depende de `processing` (la unión se hará en una capa de
orquestación futura, por ejemplo `document`); (c) ninguna clase fuera de `processing` depende de `org.apache.pdfbox..`;
(d) ninguna clase de `processing` depende de `com.anthropic..` (ya lo cubre la regla global; se hace explícito para
el módulo). No se necesita ninguna excepción.

## Riesgos

- **Imagen Docker:** el adaptador necesita los paquetes `tesseract-ocr` y `tesseract-ocr-spa` en la imagen del
  backend. Se hará en el cambio de Docker Compose; hasta entonces, sin ellos, las páginas escaneadas quedan `EMPTY`
  con aviso `OCR_UNAVAILABLE` (o `OCR_FAILED` si falta solo el idioma).
- **Versiones:** PDFBox y `jbig2-imageio` se fijan a la última versión estable publicada en Maven Central en el
  momento de implementar (tarea 1.1; no se fija aquí un número). La salida de Tesseract cambia entre versiones
  mayores, por eso los tests reales solo exigen subcadenas robustas (`181,50`).
- **Bombas de descompresión** en imágenes incrustadas: riesgo aceptado (decisión 7).
- **JPEG 2000:** las páginas escaneadas con JPX se renderizan en blanco (`OCR_NO_TEXT`) hasta que se revise la
  licencia de `jai-imageio-jpeg2000`.
- **Páginas mixtas:** una página con 10 o más caracteres nativos y el resto como imagen (por ejemplo, un sello o una
  tabla escaneada pegada) no pasa por OCR y pierde el texto de la imagen. Aceptado en este cambio.
- **PDF truncados reparables:** el parser de PDFBox reconstruye la tabla de referencias cuando puede, así que un PDF
  cortado solo por el final puede abrirse y procesarse (con las páginas que recupere). Solo es `UNREADABLE` lo que
  PDFBox no consigue abrir; los escenarios usan cortes y rellenos que no se pueden reparar. Si con la versión fijada
  alguno de esos datos se abriera (por ejemplo, con 0 páginas), se cambia el dato del escenario, no el resultado
  esperado.
- **Rendimiento:** OCR secuencial a 300 DPI tarda segundos por página; 50 páginas escaneadas pueden llevar minutos.
  Aceptable para la demo local; la API futura deberá ser asíncrona o limitar páginas escaneadas.

## Pendientes para cambios futuros

- La orquestación (procesamiento → clasificación → extracción) **no** debe llamar al LLM si todas las páginas están
  `EMPTY` (aviso `NO_TEXT_IN_DOCUMENT`): no hay nada que extraer ni citas que respaldar, y costaría dinero.
- Traducción de `RejectionCode` a respuestas HTTP en la API de subida.
