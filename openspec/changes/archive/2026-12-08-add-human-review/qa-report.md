# Informe de QA: add-human-review

Fecha: 2026-12-08. Rama `change/add-human-review`, sobre `f966e63`, con el código sin commitear.

**RESULTADO: OK. Veredicto: LISTO** para la aprobación humana (paso 7).

## 1. Builds

Desde `backend/`, sin `ANTHROPIC_API_KEY` en el entorno:

| Orden | Tests | Fallos / errores / omitidos | Resultado | Tiempo |
|---|---|---|---|---|
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify` | 926 | 0 / 0 / 0 | BUILD SUCCESS | 35,5 s |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify -Pocr` | 927 | 0 / 0 / 0 | BUILD SUCCESS | 35,9 s |

El único test de más con `-Pocr` es `TesseractRealOcrTest`. Los dos `*LiveSmokeTest` (etiqueta `llm`) no se ejecutan en
ninguno de los dos.

## 2. Trazabilidad

115 de 115 escenarios tienen un test o una comprobación del script que los cita, y todos pasan: 110 con JUnit y 5 solo
con `scripts/smoke-compose.sh`. No falta ninguno. La matriz está al final.

El cruce es automático: cita `Spec:` exacta (capacidad, requisito y escenario) contra los XML de Surefire. Además se ha
leído el cuerpo de una muestra de 6 tests. No se ha vuelto a revisar a mano el contenido de los demás; eso es del
code-reviewer.

## 3. Tareas y spec

- 19 de 19 tareas marcadas. `openspec validate add-human-review --strict`: `Change 'add-human-review' is valid`.
- `V1__create_document_tables.sql` y `compose.yaml`: sin diferencias con `main`.
- Única dependencia nueva en `pom.xml`: `spring-boot-starter-validation`.
- Los deltas tienen 44 requisitos, no los 43 que decía el encargo (document-api 17, document-review 16,
  document-persistence 6, local-deployment 4, field-validation 1). Es solo un dato del encargo: no afecta a la spec.

## 4. Prueba de humo, con la demo en marcha en el 8080

| Orden | Código | Restos (contenedores, volumen, red) |
|---|---|---|
| `scripts/smoke-compose.sh` | 0, en 36,8 s | ninguno |
| `timeout -s INT 12 scripts/smoke-compose.sh` | 124 | ninguno |

En la segunda, los eventos de Docker confirman que los dos contenedores ya habían arrancado al interrumpirla. El `mtime`
de `.env` no cambia y la salida no contiene la clave ficticia.

## 5. Flujo completo en la aplicación real, sin LLM

Proyecto `docintel-qa`, puerto 18081, fichero de entorno propio y clave vacía, comprobada dentro del contenedor antes de
enviar nada. 90 comprobaciones, 0 fallos.

Preparación: el volcado solo trae datos, así que el esquema V1 y su historial de Flyway los creó la versión de `main`,
construida aparte con `git archive main`. Después se quitó ese backend, se cargó el volcado y arrancó el del cambio, que
aplicó V2.

| Caso | Resultado |
|---|---|
| Migración | Flyway con V1 y V2 correctas; estados `NOT_REQUIRED`, `PENDING`, `NOT_REQUIRED`, `PENDING` en versión 0 |
| Lista | 200, 4 documentos, del más reciente al más antiguo |
| `llm.calls` | Igual en la lista, el detalle y `llm_call`: 2 en cada factura, 1 en el contrato, `[]` en el PDF en blanco |
| `reviewStatus=PENDING` | 2 documentos; `pending` en minúsculas da 400 `invalid-parameter` |
| PDF | 200, `application/pdf`, `nosniff`, `inline` con `filename*=UTF-8''factura-dudosa.pdf`; su SHA-256 es el guardado |
| Corregir `total` a `181.50` | 200; `TOTAL_INCOHERENTE` desaparece y el original sigue en `180.00` con su cita |
| Historial | Versión 1, `CORRECTION`, nombre, hora, de `180.00` a `181.50` |
| Repetir con la versión antigua | 409 `version-conflict`, sin cambios en la base de datos |
| 8 correcciones simultáneas (extra) | Un 200 y siete 409 |
| Aprobar con errores | Sin motivo, 422 `REQUIRED` en `reason`; con motivo, 200 `APPROVED` |
| Rechazar | Sin motivo, 422 `REQUIRED` en `reason`; con motivo, 200 `REJECTED` |
| Documento cerrado | Corregir, aprobar y rechazar, sobre uno aprobado y otro rechazado: seis 409 `review-closed` |
| Aprobar sin extracción | 409 `document-without-extraction` |
| Idiomas | El mismo 422 con `Falta este dato.` y `This value is required.`; no repite el valor enviado |
| Subidas | `factura.pdf` 503 `llm-not-configured`; `blanco.pdf` 201 `NO_TEXT` sin llamadas, y se descarga idéntico |
| PostgreSQL | 5 acciones guardadas; `md5(result::text)` idéntico antes de migrar, tras migrar, tras corregir y al final |

Para aprobar con errores con motivo se usó la factura válida del volcado, con `total` cambiado antes a un valor erróneo,
porque la dudosa ya estaba corregida. El volcado permitió todos los casos.

## 6. Seguridad

En las 66 líneas de log del backend del cambio hay 0 apariciones de: nombres de quien revisa, motivos, valores
corregidos u originales, nombres de fichero, datos de las empresas, `sk-ant`, la contraseña de la base de datos,
excepciones y trazas. Sí están las 5 líneas `Revisión registrada: id=…, acción=…`.

## No ejecutado

- Ninguna llamada real al LLM ni evaluación: el cambio no toca prompts, modelos ni extracción.
- La migración de la demo del usuario. Sigue con la versión anterior hasta que la actualice.
- La copia y restauración con `pg_dump` del README.

## Demo del usuario y Docker

| Contenedor | `Id` | `StartedAt`, igual antes y después |
|---|---|---|
| `proyectollm-backend-1` | `785bbbfd5224…` | `2026-12-08T11:06:32.725329328Z` |
| `proyectollm-postgres-1` | `d61aa60ff4ea…` | `2026-12-08T11:06:27.075625186Z` |

Los `Id` completos y la imagen de cada uno también coinciden. De `docintel-qa` no quedan contenedores, volumen, red ni
imágenes. Queda la imagen `docintel-smoke-backend:latest`, que ya existía y la prueba de humo ha reconstruido, y la caché
de construcción de Docker.

## Matriz de trazabilidad

Entre paréntesis, los casos ejecutados en el build sin `-Pocr`. Todos pasan.

### document-api

| Requisito | Escenario | Test |
|---|---|---|
| Revisión en la respuesta de un documento | Documento sin revisar | `DocumentControllerTest.documentoSinRevisar` (1) |
| Revisión en la respuesta de un documento | Documento sin extracción | `DocumentControllerTest.documentoSinExtraccion` (1) |
| Revisión en la respuesta de un documento | Volver a subir un documento revisado | `ReviewControllerTest.volverASubirUnDocumentoRevisado` (1) |
| Rutas de revisión | Corregir el total | `ReviewControllerTest.corregirElTotal` (1) |
| Rutas de revisión | Vaciar, añadir y borrar en una petición | `ReviewControllerTest.vaciarAnadirYBorrarEnUnaPeticion` (1) |
| Rutas de revisión | Revisión completa sin llamar al LLM | `EndToEndWithFakeApiTest.revisionCompletaSinLlamarAlLlm` (1) |
| Errores de la revisión | Errores por campo en los dos idiomas | `ReviewControllerTest.erroresPorCampoEnLosDosIdiomas` (1) |
| Errores de la revisión | Conflictos | `ReviewControllerTest.conflictos` (1) |
| Errores de la revisión | Cuerpo que no es JSON y documento inexistente | `ReviewControllerTest.cuerpoQueNoEsJsonYDocumentoInexistente` (1) |
| Errores de la revisión | Prioridad entre errores | `ReviewControllerTest.prioridadEntreErrores` (1) |
| Forma del cuerpo de la revisión | Version, nombre y cuerpo con otra forma | `ReviewControllerTest.versionNombreYCuerpoConOtraForma` (1) |
| Forma del cuerpo de la revisión | Cambios con otra forma | `ReviewControllerTest.cambiosConOtraForma` (1) |
| Lista de documentos | Documentos pendientes | `ReviewControllerTest.documentosPendientes` (1) |
| Lista de documentos | Página fuera de rango | `ReviewControllerTest.paginaFueraDeRango` (1) |
| Lista de documentos | Parámetros no válidos | `ReviewControllerTest.parametrosNoValidos` (1) |
| Modelos de IA en la lista | Factura con dos modelos y contrato solo clasificado | `ReviewControllerTest.facturaConDosModelosYContratoSoloClasificado` (1) |
| Descarga del PDF | PDF de una factura | `ReviewControllerTest.pdfDeUnaFactura` (1) |
| Descarga del PDF | PDF de un documento inexistente | `ReviewControllerTest.pdfDeUnDocumentoInexistente` (1) |
| Nombre saneado del PDF | Nombres peligrosos | `PdfContentDispositionTest.nombresPeligrosos` (1) |
| Métodos de las rutas de documentos | Método no permitido en un documento | `DocumentControllerTest.metodoNoPermitidoEnUnDocumento` (1) |
| Métodos de las rutas de documentos | Formato no admitido en la consulta | `DocumentControllerTest.formatoNoAdmitidoEnLaConsulta` (1) |
| Métodos de las rutas de documentos | Métodos de la colección | `DocumentControllerTest.metodosDeLaColeccion` (1) |
| Endpoint de procesamiento de documentos | Factura válida | `DocumentControllerTest.facturaValida` (1); `DocumentControllerTest.facturaValidaConIdYLocation` (1) |
| Errores como Problem Details | Falta la parte file | `DocumentControllerTest.faltaLaParteFile` (1) |
| Errores como Problem Details | Multipart mal formado en el servidor real | `RealServerMultipartTest.multipartMalFormadoEnElServidorReal` (1) |
| Errores como Problem Details | Petición que no es multipart | `DocumentControllerTest.peticionQueNoEsMultipart` (1) |
| Errores como Problem Details | Ruta inexistente | `DocumentControllerTest.rutaInexistente` (1) |
| Errores como Problem Details | Método no permitido | `DocumentControllerTest.metodoNoPermitido` (1) |
| Errores como Problem Details | Formato de respuesta no admitido sin llamar al LLM | `DocumentControllerTest.formatoDeRespuestaNoAdmitidoSinLlamarAlLlm` (1) |
| Errores como Problem Details | Ningún error sale con el formato por defecto de Spring | `DocumentControllerTest.ningunErrorSaleConElFormatoPorDefectoDeSpring` (1) |
| Extremo a extremo con el servidor falso | Factura de principio a fin | `EndToEndWithFakeApiTest.facturaDePrincipioAFin` (1) |
| Extremo a extremo con el servidor falso | Segunda subida y consulta sin llamar al servidor falso | `EndToEndWithFakeApiTest.revisionCompletaSinLlamarAlLlm` (1) |
| Tablas de mensajes es y en | Mismas claves y ningún texto en blanco | `ProblemMessagesTest.mismasClavesYNingunTextoEnBlanco` (1) |
| Tablas de mensajes es y en | Una clave por cada type y por cada código | `ProblemMessagesTest.unaClavePorCadaTypeYPorCadaCodigo` (1) |
| Tablas de mensajes es y en | Plantillas que conservan sus argumentos | `ProblemMessagesTest.plantillasQueConservanSusArgumentos` (1) |
| Tablas de mensajes es y en | Caracteres no ASCII | `ProblemMessagesTest.caracteresNoAscii` (1) |
| Tablas de mensajes es y en | Configuración del MessageSource | `ProblemMessagesTest.configuracionDelMessageSource` (1) |
| Tablas de mensajes es y en | El español no depende del idioma del sistema | `ProblemMessagesTest.elEspanolNoDependeDelIdiomaDelSistema` (1) |
| Problem Details en inglés | Errores de la petición en inglés | `DocumentControllerTest.erroresDeLaPeticionEnIngles` (1) |
| Problem Details en inglés | Fichero demasiado grande en inglés | `DocumentControllerTooLargeTest.ficheroDemasiadoGrandeEnIngles` (1) |
| Problem Details en inglés | Un byte por encima del límite en el servidor real en inglés | `RealServerMultipartTest.unBytePorEncimaDelLimiteEnElServidorRealEnIngles` (1) |
| Problem Details en inglés | PDF ilegible en inglés | `DocumentControllerTest.pdfIlegibleEnIngles` (1) |
| Problem Details en inglés | Fallos del LLM en inglés | `DocumentControllerTest.fallosDelLlmEnIngles` (1) |
| Problem Details en inglés | Error interno en inglés | `DocumentControllerTest.errorInternoEnIngles` (1) |
| Problem Details en inglés | 404, 405 y 406 en inglés | `DocumentControllerTest.errores404405Y406EnIngles` (1) |
| Contenido que no se traduce | Mismo cuerpo salvo los mensajes | `DocumentControllerTest.mismoCuerpoSalvoLosMensajes` (1) |
| Contenido que no se traduce | Motivo de un documento no soportado | `DocumentControllerTest.motivoDeUnDocumentoNoSoportado` (1) |
| Contenido que no se traduce | Extensiones de los errores sin traducir | `DocumentControllerTest.extensionesDeLosErroresSinTraducir` (1) |
| Consulta de un documento guardado | Consulta tras la subida | `DocumentControllerTest.consultaTrasLaSubida` (1) |
| Consulta de un documento guardado | Consulta en otro idioma | `DocumentControllerTest.consultaEnOtroIdioma` (1) |

### document-persistence

| Requisito | Escenario | Test |
|---|---|---|
| Migración de los documentos ya guardados | Base de datos con documentos de V1 | `MigrationFromV1Test.baseDeDatosConDocumentosDeV1` (1) |
| Acciones de revisión guardadas | Ida y vuelta de las acciones | `JpaReviewRepositoryTest.idaYVueltaDeLasAcciones` (1) |
| Acciones de revisión guardadas | Dos acciones simultáneas | `JpaReviewRepositoryTest.dosAccionesSimultaneas` (1) |
| Llamadas al LLM en la lista | Páginas, modelos y número de consultas | `JpaDocumentRepositoryTest.paginasModelosYNumeroDeConsultas` (1) |
| Lista y PDF sin leer el resultado | Consultas sin el resultado | `JpaDocumentRepositoryTest.consultasSinElResultado` (1) |
| Esquema creado por Flyway | Migración sobre una base vacía | `SchemaMigrationTest.migracionSobreUnaBaseVacia` (1) |
| Esquema creado por Flyway | Configuración de JPA | `SchemaMigrationTest.configuracionDeJpa` (1) |
| Esquema creado por Flyway | Esquema que no coincide con las entidades | `MismatchedSchemaTest.esquemaQueNoCoincideConLasEntidades` (1) |
| Datos del documento guardado | Factura guardada | `JpaDocumentRepositoryTest.facturaGuardada` (1) |
| Datos del documento guardado | Documento ambiguo sin nombre | `JpaDocumentRepositoryTest.documentoAmbiguoSinNombre` (1) |

### document-review

| Requisito | Escenario | Test |
|---|---|---|
| Estado inicial de la revisión | Estado inicial de cada resultado | `DocumentControllerTest.estadoInicialDeCadaResultado` (1) |
| Estado tras una corrección | La corrección elimina todos los errores | `ReviewServiceTest.laCorreccionEliminaTodosLosErrores` (1) |
| Estado tras una corrección | La corrección introduce un error en una factura válida | `ReviewServiceTest.laCorreccionIntroduceUnErrorEnUnaFacturaValida` (1) |
| Estado tras una corrección | Corrección sin errores en una factura válida | `ReviewServiceTest.correccionSinErroresEnUnaFacturaValida` (1) |
| Acciones permitidas | Documento cerrado | `ReviewServiceTest.documentoCerrado` (1) |
| Acciones permitidas | Documento sin extracción | `ReviewServiceTest.documentoSinExtraccion` (1) |
| Acciones permitidas | Documento inexistente | `ReviewServiceTest.documentoInexistente` (1) |
| Datos originales y datos actuales | Original intacto tras dos correcciones | `ReviewServiceTest.originalIntactoTrasDosCorrecciones` (1) |
| Corrección de un campo | Fecha, moneda y texto | `ReviewServiceTest.fechaMonedaYTexto` (1) |
| Corrección de un campo | Campos del albarán | `ReviewServiceTest.camposDelAlbaran` (1) |
| Corrección de un campo | Todas las hojas se pueden corregir | `ReviewServiceTest.todasLasHojasSePuedenCorregir` (1) |
| Cambios no válidos | Un cambio válido y otro no | `ReviewServiceTest.unCambioValidoYOtroNo` (1) |
| Cambios no válidos | Rutas que no existen | `ReviewServiceTest.rutasQueNoExisten` (1) |
| Cambios no válidos | Número de cambios | `ReviewServiceTest.numeroDeCambios` (1) |
| Formato de los valores corregidos | Valores con formato no válido | `ReviewServiceTest.valoresConFormatoNoValido` (1) |
| Formato de los valores corregidos | Textos no válidos | `ReviewServiceTest.textosNoValidos` (1) |
| Validación de los campos corregidos | Confirmar un valor sin respaldo | `ReviewServiceTest.confirmarUnValorSinRespaldo` (1) |
| Validación de los campos corregidos | Corregir una fecha con formato no válido | `ReviewServiceTest.corregirUnaFechaConFormatoNoValido` (1) |
| Validación de los campos corregidos | Vaciar un campo obligatorio con formato no válido | `ReviewServiceTest.vaciarUnCampoObligatorioConFormatoNoValido` (1) |
| Validación de los campos corregidos | Vaciar un importe de línea | `ReviewServiceTest.vaciarUnImporteDeLinea` (1) |
| Validación de los campos corregidos | NIF corregido con control incorrecto | `ReviewServiceTest.nifCorregidoConControlIncorrecto` (1) |
| Añadir y borrar entradas | Albarán sin líneas | `ReviewServiceTest.albaranSinLineas` (1) |
| Añadir y borrar entradas | Lista con formato no válido | `ReviewServiceTest.listaConFormatoNoValido` (1) |
| Añadir y borrar entradas | Borrar una línea inventada | `ReviewServiceTest.borrarUnaLineaInventada` (1) |
| Añadir y borrar entradas | La línea siguiente no hereda la corrección | `ReviewServiceTest.laLineaSiguienteNoHeredaLaCorreccion` (1) |
| Añadir y borrar entradas | Borrar la última línea y añadir otra | `ReviewServiceTest.borrarLaUltimaLineaYAnadirOtra` (1) |
| Añadir y borrar entradas | Índices de dos cifras | `ReviewServiceTest.indicesDeDosCifras` (1) |
| Añadir y borrar entradas | Entrada de IVA que faltaba | `ReviewServiceTest.entradaDeIvaQueFaltaba` (1) |
| Aprobación | Aprobar con errores | `ReviewServiceTest.aprobarConErrores` (1) |
| Aprobación | Aprobar sin errores | `ReviewServiceTest.aprobarSinErrores` (1) |
| Rechazo | Rechazar una factura válida | `ReviewServiceTest.rechazarUnaFacturaValida` (1) |
| Nombre y motivo | Límites del nombre y del motivo | `ReviewServiceTest.limitesDelNombreYDelMotivo` (1) |
| Nombre y motivo | Nombre libre sin espacios exteriores | `ReviewServiceTest.nombreLibreSinEspaciosExteriores` (1) |
| Control de versiones | Dos personas con la misma versión | `ReviewServiceTest.dosPersonasConLaMismaVersion` (1) |
| Control de versiones | Carrera al guardar | `ReviewServiceTest.carreraAlGuardar` (1) |
| Historial | Corrección y aprobación | `ReviewServiceTest.correccionYAprobacion` (1) |
| Registro de la revisión sin datos | Log de una revisión | `ReviewServiceTest.logDeUnaRevision` (1) |
| Independencia del módulo review | Reglas de arquitectura de review | `ArchitectureTest.reviewSoloConoceExtractionYValidation` (1) |

### field-validation

| Requisito | Escenario | Test |
|---|---|---|
| Respaldo de cada campo con su cita | Cita presente con distinto espaciado y mayúsculas | `QuoteSupportValidationTest.citaPresenteConDistintoEspaciadoYMayusculas` (1) |
| Respaldo de cada campo con su cita | Cita que no está en la página | `QuoteSupportValidationTest.citaQueNoEstaEnLaPagina` (1) |
| Respaldo de cada campo con su cita | Cita en otra página | `QuoteSupportValidationTest.citaEnOtraPagina` (1) |
| Respaldo de cada campo con su cita | Valor sin cita | `QuoteSupportValidationTest.valorSinCita` (1) |
| Respaldo de cada campo con su cita | Cita en blanco | `QuoteSupportValidationTest.citaEnBlanco` (1) |
| Respaldo de cada campo con su cita | Página inexistente | `QuoteSupportValidationTest.paginaInexistente` (1) |
| Respaldo de cada campo con su cita | Valor sin página | `QuoteSupportValidationTest.valorSinPagina` (1) |
| Respaldo de cada campo con su cita | Campo ausente no necesita cita | `QuoteSupportValidationTest.campoAusenteNoNecesitaCita` (1) |
| Respaldo de cada campo con su cita | Campo corregido por una persona | `QuoteSupportValidationTest.campoCorregidoPorUnaPersona` (1) |

### local-deployment

| Requisito | Escenario | Test |
|---|---|---|
| Revisión en la prueba de humo | Rechazo de un documento en blanco | `scripts/smoke-compose.sh` |
| Puerto propio de la prueba de humo | Ficheros de la prueba de humo | `LocalDeploymentFilesTest.ficherosDeLaPruebaDeHumo` (1) |
| Puerto propio de la prueba de humo | Prueba de humo con la demo en marcha | `scripts/smoke-compose.sh` |
| Red de la demo | Puerto y dirección en los ficheros | `LocalDeploymentFilesTest.puertoYDireccionEnLosFicheros` (1) |
| Red de la demo | Puerto publicado solo en local | `scripts/smoke-compose.sh` |
| Clave del LLM en tiempo de ejecución | Clave en compose.yaml | `LocalDeploymentFilesTest.claveEnComposeYaml` (1) |
| Clave del LLM en tiempo de ejecución | Demo sin clave | `scripts/smoke-compose.sh` |
| Clave del LLM en tiempo de ejecución | Clave de .env ignorada por la prueba de humo | `scripts/smoke-compose.sh` |
