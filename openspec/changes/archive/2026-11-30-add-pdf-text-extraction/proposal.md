# Propuesta: add-pdf-text-extraction

## Why

El contrato del extractor (`DocumentExtractor.extract(type, Map<Integer, String> pageTexts)`) y la regla de respaldo
de citas (`SIN_RESPALDO`) trabajan sobre el texto por página de un documento, pero hoy nada produce ese texto: los
tests lo construyen a mano. Para procesar un PDF real de factura o albarán falta el primer eslabón de la cadena:
recibir el fichero, comprobar que es un PDF aceptable y obtener su texto página a página, recurriendo a OCR solo en
las páginas escaneadas que no traen texto nativo.

Sin este paso no se puede montar la API de subida, ni ejecutar la evaluación con documentos, ni comprobar citas
contra el texto que realmente contiene el PDF.

## What Changes

- **Nueva capacidad `pdf-text-extraction`** en el módulo `com.docintel.processing` (sin REST todavía): la entrada es
  el contenido del fichero (`byte[]` o `InputStream`) y un nombre informativo.
- **Validación del fichero con resultado tipado** (sin excepciones genéricas): el contenido debe empezar por la
  firma `%PDF-` (la extensión y el tipo de contenido se ignoran), no superar un tamaño máximo configurable (10 MiB
  por defecto) ni un número máximo de páginas configurable (50 por defecto). Los rechazos llevan un código:
  `TOO_LARGE`, `NOT_A_PDF`, `ENCRYPTED`, `UNREADABLE`, `NO_PAGES` y `TOO_MANY_PAGES`.
- **Texto nativo por página con Apache PDFBox:** mapa `{1: …, 2: …}` con todas las páginas en orden.
- **Detección determinista de páginas sin texto útil:** una página con menos de 10 caracteres no blancos
  (configurable) se considera escaneada y solo esas pasan por OCR.
- **OCR detrás de un puerto propio `OcrEngine`** (`recognize(OcrRequest(pageNumber, image, dpi))`): la página se
  renderiza con PDFBox (300 DPI por defecto) y se reconoce en español (`spa`). Adaptador real que invoca el binario
  `tesseract` por línea de comandos, sin shell, con entorno mínimo (sin secretos), tiempo máximo y ficheros
  temporales que se borran. Si Tesseract no está, falla o agota el tiempo, la página queda vacía (`EMPTY`) con un
  aviso y el resto del documento se procesa.
- **Límite de memoria del renderizado:** `ocr.max-image-pixels` (40 000 000 por defecto). Si una página lo supera al
  DPI configurado, se baja el DPI de esa página (mínimo 150); si ni así cabe, la página queda `EMPTY` con el aviso
  `OCR_PAGE_TOO_LARGE` sin renderizarse.
- **Escaneos JBIG2:** se añade `org.apache.pdfbox:jbig2-imageio` para que PDFBox pueda renderizarlos.
- **Resultado del procesamiento:** texto, origen (`NATIVE`, `OCR`, `EMPTY`) y DPI efectivo del OCR por página, avisos y metadatos (nombre,
  tamaño, número de páginas, páginas enviadas a OCR, duración). El mapa de texto por página se pasa tal cual a
  `DocumentExtractor`, cuyo contrato no cambia.
- **Configuración** `docintel.processing.*` con valores por defecto y validación de los valores.
- **Reglas de arquitectura:** `processing` no depende de `extraction` ni de `validation` (ni al revés), PDFBox solo se
  usa dentro de `processing` y ninguna clase de `processing` depende de un SDK de LLM.
- **Tests:** todos los PDF de prueba se generan en los tests con PDFBox (sin documentos reales). Los unitarios usan un
  `OcrEngine` falso; los de integración con Tesseract real llevan la etiqueta `ocr`, se excluyen del build por
  defecto, se ejecutan con el perfil Maven `ocr` y se saltan con un aviso claro si `tesseract` o el idioma `spa` no
  están instalados. Ningún test llama a un LLM.

## Capacidades afectadas

- `pdf-text-extraction` (nueva): todos los requisitos de este cambio son `ADDED`.
- `extraction-schema`, `field-validation` y `document-classification` no cambian. Solo se añaden reglas de
  arquitectura que fijan que `extraction` y `validation` no dependen de `processing`.

## Decisiones confirmadas por el usuario al aprobar la spec

1. Un PDF cifrado solo con contraseña de propietario se procesa; `ENCRYPTED` solo si pide contraseña de usuario.
2. Se incluye ya `jbig2-imageio`; `jai-imageio-jpeg2000` queda aplazado por su licencia.
3. El umbral de texto útil se mantiene en 10 caracteres no blancos, ajustable con el dataset.
4. Un documento sin texto da el aviso `NO_TEXT_IN_DOCUMENT` y no se rechaza; la orquestación futura no debe llamar al
   LLM en ese caso.
5. Los códigos de API y de proceso van en inglés; `FindingCode` sigue en español por herencia.
6. Bajar el DPI de una página grande no genera aviso; el DPI efectivo queda en `ProcessedPage.ocrDpi`.
7. `ocr.dpi` admite de 150 a 600 (150 es el DPI mínimo del límite de píxeles).

## Qué queda fuera

- API REST o subida HTTP del fichero, y su traducción de códigos de rechazo a respuestas HTTP.
- Persistencia del documento, del texto o del resultado del procesamiento.
- Llamada al LLM, orquestación procesamiento → clasificación → extracción → validación.
- Clasificación real del tipo de documento.
- Docker Compose y Dockerfile (la imagen deberá incluir `tesseract-ocr` y `tesseract-ocr-spa`; ver riesgos en
  `design.md`).
- Decodificación de escaneos JPEG 2000 (`jai-imageio-jpeg2000`): aplazada hasta revisar su licencia.
- Defensa frente a bombas de descompresión en imágenes incrustadas (riesgo aceptado, ver `design.md`).
- Mejora de la imagen antes del OCR (enderezado, binarización, eliminación de ruido) y detección de orientación.
- OCR de imágenes incrustadas en páginas que ya tienen texto nativo suficiente (páginas mixtas).
- Formularios (AcroForm), anotaciones o adjuntos del PDF como fuente de datos.
- Análisis de maquetación o de tablas, y coordenadas del texto.
- PDF que exigen contraseña para abrirse: se rechazan, no se intenta descifrarlos.
