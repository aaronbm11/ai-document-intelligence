# QA report: define-document-domain

- Fecha: 2026-11-30
- Rama: `change/define-document-domain` (código de `backend/` sin commitear)
- Responsable: qa-evaluator (paso 6)
- **Resultado: OK**

## 1. Build y tests

JDK: `/usr/lib/jvm/java-21-openjdk-amd64`.

| Comando (desde `backend/`) | Resultado |
|---|---|
| `./mvnw -B clean verify` (con red) | `BUILD SUCCESS`, exit 0. `Tests run: 249, Failures: 0, Errors: 0, Skipped: 0` |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B verify` (offline, tarea 8.1) | `BUILD SUCCESS`, exit 0. `Tests run: 249, Failures: 0, Errors: 0, Skipped: 0` |

Clases de test (24): ArchitectureTest (13), TaxIdValidationTest (10), FormatIssueRuleTest (3), TaxIdCheckerTest (17),
QuoteSupportRuleTest (1), DeliveryNoteValidatorTest (15), InvoiceValidatorTest (34), QuoteSupportValidationTest (8),
ValidationReportTest (7), EndToEndWithoutLlmTest (2), BackendApplicationTests (1), ExtractionServiceTest (4),
SchemaModelAlignmentTest (3), ExtractionMetadataTest (7), ExtractedFieldTest (4), DeliveryNoteNormalizerTest (12),
InvoiceNormalizerTest (34), AmountParserTest (26), PercentageCurrencyTaxIdParserTest (12), DateParserTest (10),
RawOutputSchemaTest (7), ClassificationAndRoutingTest (10), DocumentTypeTest (3), DocumentExtractorContractTest (6).

No hay Docker Compose en este cambio: no aplica comprobar el arranque.

## 2. Versión de Spring Boot

`curl -s https://start.spring.io/metadata/client -H 'Accept: application/json'` → `bootVersion.default = 4.2.0.RELEASE`.
Versiones estables ofrecidas: 4.2.0, 4.1.3, 4.0.10 (el resto son SNAPSHOT). `backend/pom.xml` usa
`spring-boot-starter-parent` 4.2.0: es la última estable. Conforme con la tarea 1.1.

## 3. Tareas

`tasks.md`: 24 casillas, 24 marcadas `[x]`, 0 sin marcar.

## 4. OpenSpec

`openspec validate define-document-domain --strict` → `Change 'define-document-domain' is valid`.

## 5. Evaluación del LLM

No aplica: el cambio no afecta a la extracción real, prompts ni modelos. No se ha hecho ninguna llamada a un LLM.

## 6. Matriz de trazabilidad

Método: para cada `#### Scenario` de los tres deltas se busca en `backend/src/test` el comentario
`// Spec: <capability> / Requirement: <req> / Scenario: <esc>` (coincidencia exacta), se localiza el método de test
que le sigue y se cruza con `backend/target/surefire-reports/TEST-*.xml`.

**Resumen: 153 escenarios / 153 con test / 153 pasan.** No hay citas huérfanas (citas a escenarios inexistentes en los deltas).

| Capacidad | Escenarios | Con test | Pasan |
|---|---|---|---|
| document-classification | 14 | 14 | 14 |
| extraction-schema | 81 | 81 | 81 |
| field-validation | 58 | 58 | 58 |

### document-classification (14 escenarios, 14 con test, 14 pasan)

| Requirement | Scenario | Test | Estado |
|---|---|---|---|
| Tipos de documento cerrados | Conjunto de tipos | `DocumentTypeTest.elCatalogoTieneExactamenteTresTiposEnOrden` | PASA |
| Tipos de documento cerrados | Tipo desconocido rechazado | `DocumentTypeTest.unTipoDesconocidoSeRechazaYNoSeCreaClasificacion` | PASA |
| Representación del resultado de clasificación | Un único candidato | `ClassificationAndRoutingTest.unUnicoCandidatoEsElTipoResuelto` | PASA |
| Representación del resultado de clasificación | Varios candidatos | `ClassificationAndRoutingTest.variosCandidatosSonAmbiguosYSinTipoResuelto` | PASA |
| Representación del resultado de clasificación | Lista de candidatos vacía | `ClassificationAndRoutingTest.listaDeCandidatosVaciaSeRechaza` | PASA |
| Representación del resultado de clasificación | Motivo nulo o en blanco | `ClassificationAndRoutingTest.motivoNuloOEnBlancoSeRechaza` | PASA |
| Representación del resultado de clasificación | Candidatos duplicados | `ClassificationAndRoutingTest.candidatosDuplicadosSeRechazan` | PASA |
| Decisión de enrutado según la clasificación | Factura va a extracción | `ClassificationAndRoutingTest.facturaVaAExtraccion` | PASA |
| Decisión de enrutado según la clasificación | Albarán va a extracción | `ClassificationAndRoutingTest.albaranVaAExtraccion` | PASA |
| Decisión de enrutado según la clasificación | Contrato marcado como no soportado | `ClassificationAndRoutingTest.contratoMarcadoComoNoSoportado` | PASA |
| Decisión de enrutado según la clasificación | Ambigüedad entre factura y no soportado | `ClassificationAndRoutingTest.ambiguedadEntreFacturaYNoSoportadoVaARevision` | PASA |
| Solo se extraen documentos soportados y no ambiguos | Documento no soportado no llega al extractor | `ExtractionServiceTest.documentoNoSoportadoNoLlegaAlExtractor` | PASA |
| Solo se extraen documentos soportados y no ambiguos | Documento ambiguo no llega al extractor | `ExtractionServiceTest.documentoAmbiguoNoLlegaAlExtractor` | PASA |
| Solo se extraen documentos soportados y no ambiguos | Factura llega al extractor con su tipo | `ExtractionServiceTest.facturaLlegaAlExtractorConSuTipo` | PASA |

### extraction-schema (81 escenarios, 81 con test, 81 pasan)

| Requirement | Scenario | Test | Estado |
|---|---|---|---|
| Forma de un campo extraído | Campo presente con evidencia | `ExtractedFieldTest.campoPresenteConEvidencia` | PASA |
| Forma de un campo extraído | Campo ausente | `ExtractedFieldTest.campoAusente` | PASA |
| Forma de un campo extraído | Valor nulo con evidencia rechazado | `ExtractedFieldTest.valorNuloConEvidenciaSeRechaza` | PASA |
| Forma de un campo extraído | Página no positiva rechazada | `ExtractedFieldTest.paginaNoPositivaSeRechaza` | PASA |
| Cualquier campo puede llegar ausente | Factura sin número se normaliza | `InvoiceNormalizerTest.facturaSinNumeroSeNormaliza` | PASA |
| Los campos ausentes no se infieren | Moneda no deducida del símbolo del importe | `InvoiceNormalizerTest.monedaNoDeducidaDelSimboloDelImporte` | PASA |
| Los campos ausentes no se infieren | Vencimiento no calculado | `InvoiceNormalizerTest.vencimientoNoCalculado` | PASA |
| Los campos ausentes no se infieren | Base imponible no calculada a partir de las líneas | `InvoiceNormalizerTest.baseImponibleNoCalculadaAPartirDeLasLineas` | PASA |
| Campos de cabecera de la factura | Cabecera completa | `InvoiceNormalizerTest.cabeceraCompleta` | PASA |
| Campos de cabecera de la factura | Cabecera mínima | `InvoiceNormalizerTest.cabeceraMinima` | PASA |
| Emisor y receptor de la factura | Partes completas | `InvoiceNormalizerTest.partesCompletas` | PASA |
| Líneas de la factura | Dos líneas en orden | `InvoiceNormalizerTest.dosLineasEnOrden` | PASA |
| Líneas de la factura | Factura sin líneas | `InvoiceNormalizerTest.facturaSinLineas` | PASA |
| Impuestos de la factura | Varios tipos de IVA | `InvoiceNormalizerTest.variosTiposDeIva` | PASA |
| Impuestos de la factura | Retención de IRPF | `InvoiceNormalizerTest.retencionDeIrpf` | PASA |
| Impuestos de la factura | Sin retención | `InvoiceNormalizerTest.sinRetencion` | PASA |
| Campos de cabecera del albarán | Cabecera completa del albarán | `DeliveryNoteNormalizerTest.cabeceraCompletaDelAlbaran` | PASA |
| Campos de cabecera del albarán | Número de bultos no entero | `DeliveryNoteNormalizerTest.numeroDeBultosNoEntero` | PASA |
| Firma de recepción solo afirmativa | Firma presente con cita | `DeliveryNoteNormalizerTest.firmaPresenteConCita` | PASA |
| Firma de recepción solo afirmativa | Firma sin información | `DeliveryNoteNormalizerTest.firmaSinInformacion` | PASA |
| Firma de recepción solo afirmativa | El extractor entrega false | `DeliveryNoteNormalizerTest.elExtractorEntregaFalse` | PASA |
| Proveedor y cliente del albarán | Cliente sin NIF | `DeliveryNoteNormalizerTest.clienteSinNif` | PASA |
| Líneas del albarán | Albarán no valorado | `DeliveryNoteNormalizerTest.albaranNoValorado` | PASA |
| Líneas del albarán | Albarán valorado | `DeliveryNoteNormalizerTest.albaranValorado` | PASA |
| Normalización de fechas | Fecha con barras | `DateParserTest.fechaConBarras` | PASA |
| Normalización de fechas | Fecha con un dígito y guiones | `DateParserTest.fechaConUnDigitoYGuiones` | PASA |
| Normalización de fechas | Fecha ya en ISO | `DateParserTest.fechaYaEnIso` | PASA |
| Normalización de fechas | Fecha con el mes en texto | `DateParserTest.fechaConElMesEnTexto` | PASA |
| Normalización de fechas | Fecha con el mes en texto y mayúsculas | `DateParserTest.fechaConElMesEnTextoYMayusculas` | PASA |
| Normalización de fechas | Mes en otro idioma | `InvoiceNormalizerTest.mesEnOtroIdiomaEnIssueDate, DateParserTest.mesEnOtroIdiomaNoSeNormaliza` | PASA |
| Normalización de fechas | Fecha inexistente | `InvoiceNormalizerTest.fechaInexistenteEnIssueDate, DateParserTest.fechaInexistenteNoSeNormaliza` | PASA |
| Normalización de fechas | Año de dos dígitos | `InvoiceNormalizerTest.anoDeDosDigitosEnIssueDate, DateParserTest.anoDeDosDigitosNoSeNormaliza` | PASA |
| Normalización de importes y cantidades | Formato español con miles | `AmountParserTest.formatoEspanolConMiles` | PASA |
| Normalización de importes y cantidades | Formato anglosajón con miles | `AmountParserTest.formatoAnglosajonConMiles` | PASA |
| Normalización de importes y cantidades | Espacio como separador de miles y símbolo de euro | `AmountParserTest.espacioComoSeparadorDeMilesYSimboloDeEuro` | PASA |
| Normalización de importes y cantidades | Espacio como único separador | `AmountParserTest.espacioComoUnicoSeparador` | PASA |
| Normalización de importes y cantidades | Espacio duro como separador de miles | `AmountParserTest.espacioDuroComoSeparadorDeMiles` | PASA |
| Normalización de importes y cantidades | Grupo de miles con espacio mal formado | `InvoiceNormalizerTest.grupoDeMilesConEspacioMalFormadoEnTotal, AmountParserTest.grupoDeMilesConEspacioMalFormado` | PASA |
| Normalización de importes y cantidades | Importe con código de moneda pegado | `InvoiceNormalizerTest.importeConCodigoDeMonedaPegado, AmountParserTest.importeConCodigoDeMonedaPegado` | PASA |
| Normalización de importes y cantidades | Importe con símbolo de euro pegado | `AmountParserTest.importeConSimboloDeEuroPegado` | PASA |
| Normalización de importes y cantidades | Importe con texto no monetario | `InvoiceNormalizerTest.importeConTextoNoMonetarioEnTotal, AmountParserTest.importeConTextoNoMonetario` | PASA |
| Normalización de importes y cantidades | Varios separadores de miles | `AmountParserTest.variosSeparadoresDeMiles` | PASA |
| Normalización de importes y cantidades | Coma decimal sin miles | `AmountParserTest.comaDecimalSinMiles` | PASA |
| Normalización de importes y cantidades | Precio con tres decimales y parte entera cero | `AmountParserTest.precioConTresDecimalesYParteEnteraCero` | PASA |
| Normalización de importes y cantidades | Separador único ambiguo | `InvoiceNormalizerTest.separadorUnicoAmbiguoEnTotal, AmountParserTest.separadorUnicoAmbiguo` | PASA |
| Normalización de importes y cantidades | Grupo de miles mal formado | `InvoiceNormalizerTest.grupoDeMilesMalFormadoEnTaxableBase, AmountParserTest.grupoDeMilesMalFormado` | PASA |
| Normalización de importes y cantidades | Importe negativo | `AmountParserTest.importeNegativo` | PASA |
| Normalización de porcentajes | Porcentaje con símbolo y espacio | `PercentageCurrencyTaxIdParserTest.porcentajeConSimboloYEspacio` | PASA |
| Normalización de porcentajes | Porcentaje con decimales | `PercentageCurrencyTaxIdParserTest.porcentajeConDecimales` | PASA |
| Normalización de porcentajes | Porcentaje no numérico | `InvoiceNormalizerTest.porcentajeNoNumericoEnTaxBreakdown, PercentageCurrencyTaxIdParserTest.porcentajeNoNumerico` | PASA |
| Normalización de la moneda | Código en minúsculas | `PercentageCurrencyTaxIdParserTest.codigoEnMinusculas` | PASA |
| Normalización de la moneda | Símbolo del euro | `PercentageCurrencyTaxIdParserTest.simboloDelEuro` | PASA |
| Normalización de la moneda | Símbolo ambiguo | `InvoiceNormalizerTest.simboloAmbiguoEnCurrency, PercentageCurrencyTaxIdParserTest.simboloAmbiguo` | PASA |
| Normalización de la moneda | Código inexistente | `InvoiceNormalizerTest.codigoInexistenteEnCurrency, PercentageCurrencyTaxIdParserTest.codigoInexistente` | PASA |
| Normalización de la moneda | Moneda no consta | `InvoiceNormalizerTest.monedaNoConsta` | PASA |
| Normalización de identificadores fiscales | NIF con guion y minúsculas | `PercentageCurrencyTaxIdParserTest.nifConGuionYMinusculas` | PASA |
| Normalización de identificadores fiscales | NIF-IVA con prefijo ES | `PercentageCurrencyTaxIdParserTest.nifIvaConPrefijoEs` | PASA |
| Normalización de identificadores fiscales | Prefijo ES con espacio y minúsculas | `PercentageCurrencyTaxIdParserTest.prefijoEsConEspacioYMinusculas` | PASA |
| Normalización de identificadores fiscales | Identificador extranjero se conserva | `InvoiceNormalizerTest.identificadorExtranjeroSeConservaSinIncidencia, PercentageCurrencyTaxIdParserTest.identificadorExtranjeroSeConserva` | PASA |
| Normalización de identificadores fiscales | NIF con control incorrecto se conserva | `InvoiceNormalizerTest.nifConControlIncorrectoSeConservaSinIncidencia, PercentageCurrencyTaxIdParserTest.nifConControlIncorrectoSeConserva` | PASA |
| Incidencias de formato | Incidencia en una línea | `InvoiceNormalizerTest.incidenciaEnUnaLinea` | PASA |
| Incidencias de formato | Página bruta no válida | `InvoiceNormalizerTest.paginaBrutaNoValida` | PASA |
| Incidencias de formato | Valor bruto nulo con evidencia | `InvoiceNormalizerTest.valorBrutoNuloConEvidencia` | PASA |
| Esquemas JSON de la salida bruta | Salida bruta de factura válida | `RawOutputSchemaTest.salidaBrutaDeFacturaValida` | PASA |
| Esquemas JSON de la salida bruta | Campo sin la clave quote | `RawOutputSchemaTest.campoSinLaClaveQuote` | PASA |
| Esquemas JSON de la salida bruta | Propiedad no prevista | `RawOutputSchemaTest.propiedadNoPrevista` | PASA |
| Esquemas JSON de la salida bruta | Página cero | `RawOutputSchemaTest.paginaCero` | PASA |
| Esquemas JSON de la salida bruta | Firma con valor false | `RawOutputSchemaTest.firmaConValorFalse` | PASA |
| Esquemas JSON de la salida bruta | Esquema y modelo alineados | `SchemaModelAlignmentTest.esquemaYModeloDeFacturaAlineados, SchemaModelAlignmentTest.esquemaYModeloDeAlbaranAlineados` | PASA |
| Contrato del extractor de documentos | Extracción de factura con el extractor falso | `DocumentExtractorContractTest.extraccionDeFacturaConElExtractorFalso` | PASA |
| Contrato del extractor de documentos | Tipo no soportado rechazado | `DocumentExtractorContractTest.tipoNoSoportadoRechazado` | PASA |
| Contrato del extractor de documentos | Texto por página vacío rechazado | `DocumentExtractorContractTest.textoPorPaginaVacioRechazado` | PASA |
| Contrato del extractor de documentos | Número de página no válido rechazado | `DocumentExtractorContractTest.numeroDePaginaNoValidoRechazado` | PASA |
| Metadatos de la extracción | El extractor falso no aporta metadatos | `DocumentExtractorContractTest.elExtractorFalsoNoAportaMetadatos` | PASA |
| Metadatos de la extracción | Metadatos completos | `ExtractionMetadataTest.metadatosCompletos` | PASA |
| Metadatos de la extracción | Tokens negativos rechazados | `ExtractionMetadataTest.tokensNegativosRechazados` | PASA |
| Metadatos de la extracción | Modelo en blanco rechazado | `ExtractionMetadataTest.modeloEnBlancoRechazado` | PASA |
| Metadatos de la extracción | Versión de prompt nula o en blanco rechazada | `ExtractionMetadataTest.versionDePromptNulaOEnBlancoRechazada` | PASA |
| Metadatos de la extracción | Coste estimado negativo rechazado | `ExtractionMetadataTest.costeEstimadoNegativoRechazado` | PASA |
| Independencia del proveedor de LLM | Ninguna clase depende de un SDK de LLM | `ArchitectureTest.ningunaClaseFueraDeLosAdaptadoresDependeDeUnSdkDeLlm` | PASA |
| Independencia del proveedor de LLM | Los tests no llaman a un LLM real | `EndToEndWithoutLlmTest.facturaDe18150EsValida, EndToEndWithoutLlmTest.mismaFacturaConTotal18000NecesitaRevision` | PASA |

### field-validation (58 escenarios, 58 con test, 58 pasan)

| Requirement | Scenario | Test | Estado |
|---|---|---|---|
| Hallazgos de validación | Varios errores a la vez | `InvoiceValidatorTest.variosErroresALaVez` | PASA |
| Decisión global | Factura coherente es válida | `InvoiceValidatorTest.facturaCoherenteEsValida` | PASA |
| Decisión global | Solo avisos sigue siendo válido | `InvoiceValidatorTest.soloAvisosSigueSiendoValido` | PASA |
| Decisión global | Un error obliga a revisión | `InvoiceValidatorTest.unErrorObligaARevision` | PASA |
| Campos obligatorios de la factura | Falta el NIF del emisor | `InvoiceValidatorTest.faltaElNifDelEmisor` | PASA |
| Campos obligatorios de la factura | Falta el total | `InvoiceValidatorTest.faltaElTotal` | PASA |
| Campos obligatorios de la factura | Opcionales ausentes no generan hallazgos | `InvoiceValidatorTest.opcionalesAusentesNoGeneranHallazgos` | PASA |
| Suma de líneas igual a la base imponible | Suma coherente | `InvoiceValidatorTest.sumaCoherente` | PASA |
| Suma de líneas igual a la base imponible | Diferencia en el límite de la tolerancia | `InvoiceValidatorTest.diferenciaEnElLimiteDeLaTolerancia` | PASA |
| Suma de líneas igual a la base imponible | Suma incoherente | `InvoiceValidatorTest.sumaIncoherente` | PASA |
| Suma de líneas igual a la base imponible | Factura sin líneas | `InvoiceValidatorTest.facturaSinLineasNoEvaluaLaSuma` | PASA |
| Total coherente con base, IVA e IRPF | IVA 21 % sin retención | `InvoiceValidatorTest.iva21SinRetencion` | PASA |
| Total coherente con base, IVA e IRPF | Total incoherente | `InvoiceValidatorTest.totalIncoherente` | PASA |
| Total coherente con base, IVA e IRPF | Diferencia de dos céntimos | `InvoiceValidatorTest.diferenciaDeDosCentimos` | PASA |
| Total coherente con base, IVA e IRPF | Con retención de IRPF | `InvoiceValidatorTest.conRetencionDeIrpf` | PASA |
| Total coherente con base, IVA e IRPF | Varios tipos de IVA | `InvoiceValidatorTest.variosTiposDeIva` | PASA |
| Total coherente con base, IVA e IRPF | Base imponible ausente | `InvoiceValidatorTest.baseImponibleAusente` | PASA |
| Total coherente con base, IVA e IRPF | Retención parcial sin cuota | `InvoiceValidatorTest.retencionParcialSinCuota` | PASA |
| Cuota de IVA coherente con base y tipo | Cuota correcta | `InvoiceValidatorTest.cuotaCorrecta` | PASA |
| Cuota de IVA coherente con base y tipo | Cuota incorrecta en la segunda entrada | `InvoiceValidatorTest.cuotaIncorrectaEnLaSegundaEntrada` | PASA |
| Cuota de IVA coherente con base y tipo | Tipo ausente en una entrada | `InvoiceValidatorTest.tipoAusenteEnUnaEntrada` | PASA |
| Regla de coherencia no evaluable | Orden de entradas de cada regla | `InvoiceValidatorTest.ordenDeEntradasDeLaSumaDeLineas, InvoiceValidatorTest.ordenDeEntradasDeLaCuotaDeIva, InvoiceValidatorTest.ordenDeEntradasDelTotalEmpiezaPorLaBase, DeliveryNoteValidatorTest.ordenDeEntradasDelAlbaranValorado` | PASA |
| Regla de coherencia no evaluable | Importe de línea con formato inválido | `InvoiceValidatorTest.importeDeLineaConFormatoInvalido` | PASA |
| Regla de coherencia no evaluable | Dos importes de línea ausentes | `InvoiceValidatorTest.dosImportesDeLineaAusentes` | PASA |
| Regla de coherencia no evaluable | Cuota de IVA ausente | `InvoiceValidatorTest.cuotaDeIvaAusente` | PASA |
| Regla de coherencia no evaluable | Orden de entradas en la regla del total | `InvoiceValidatorTest.ordenDeEntradasEnLaReglaDelTotal` | PASA |
| Identificador fiscal con control válido | CIF con dígito de control válido | `TaxIdValidationTest.cifConDigitoDeControlValido` | PASA |
| Identificador fiscal con control válido | CIF con dígito de control incorrecto | `TaxIdValidationTest.cifConDigitoDeControlIncorrecto` | PASA |
| Identificador fiscal con control válido | DNI válido e inválido | `TaxIdValidationTest.dniValidoEInvalido` | PASA |
| Identificador fiscal con control válido | NIE válido | `TaxIdValidationTest.nieValido` | PASA |
| Identificador fiscal con control válido | Formato no reconocido | `TaxIdValidationTest.formatoNoReconocido` | PASA |
| Identificador fiscal con control válido | NIF de cliente ausente | `TaxIdValidationTest.nifDeClienteAusente` | PASA |
| Letras y carácter de control del CIF | CIF con letra inicial no admitida | `TaxIdValidationTest.cifConLetraInicialNoAdmitida` | PASA |
| Letras y carácter de control del CIF | CIF con letra de control válida | `TaxIdValidationTest.cifConLetraDeControlValida` | PASA |
| Letras y carácter de control del CIF | CIF que exige letra con dígito | `TaxIdValidationTest.cifQueExigeLetraConDigito` | PASA |
| Letras y carácter de control del CIF | Letra de organización que admite ambos | `TaxIdValidationTest.letraDeOrganizacionQueAdmiteAmbos` | PASA |
| Vencimiento posterior o igual a la emisión | Vencimiento el mismo día | `InvoiceValidatorTest.vencimientoElMismoDia` | PASA |
| Vencimiento posterior o igual a la emisión | Vencimiento anterior | `InvoiceValidatorTest.vencimientoAnterior` | PASA |
| Campos obligatorios del albarán | Falta la fecha del albarán | `DeliveryNoteValidatorTest.faltaLaFechaDelAlbaran` | PASA |
| Albarán con al menos una línea | Albarán sin líneas | `DeliveryNoteValidatorTest.albaranSinLineas` | PASA |
| Cantidades de albarán positivas | Cantidad cero | `DeliveryNoteValidatorTest.cantidadCero` | PASA |
| Cantidades de albarán positivas | Cantidad negativa | `DeliveryNoteValidatorTest.cantidadNegativa` | PASA |
| Cantidades de albarán positivas | Cantidad ausente | `DeliveryNoteValidatorTest.cantidadAusente` | PASA |
| Cantidades de albarán positivas | Cantidad decimal positiva | `DeliveryNoteValidatorTest.cantidadDecimalPositiva` | PASA |
| Albarán valorado coherente con su total | Albarán valorado coherente | `DeliveryNoteValidatorTest.albaranValoradoCoherente` | PASA |
| Albarán valorado coherente con su total | Albarán valorado incoherente | `DeliveryNoteValidatorTest.albaranValoradoIncoherente` | PASA |
| Albarán valorado coherente con su total | Albarán no valorado con total | `DeliveryNoteValidatorTest.albaranNoValoradoConTotal` | PASA |
| Albarán valorado coherente con su total | Albarán valorado sin total | `DeliveryNoteValidatorTest.albaranValoradoSinTotal` | PASA |
| Albarán valorado coherente con su total | Albarán valorado con un importe de línea ausente | `DeliveryNoteValidatorTest.albaranValoradoConUnImporteDeLineaAusente` | PASA |
| Respaldo de cada campo con su cita | Cita presente con distinto espaciado y mayúsculas | `QuoteSupportValidationTest.citaPresenteConDistintoEspaciadoYMayusculas` | PASA |
| Respaldo de cada campo con su cita | Cita que no está en la página | `QuoteSupportValidationTest.citaQueNoEstaEnLaPagina` | PASA |
| Respaldo de cada campo con su cita | Cita en otra página | `QuoteSupportValidationTest.citaEnOtraPagina` | PASA |
| Respaldo de cada campo con su cita | Valor sin cita | `QuoteSupportValidationTest.valorSinCita` | PASA |
| Respaldo de cada campo con su cita | Cita en blanco | `QuoteSupportValidationTest.citaEnBlanco` | PASA |
| Respaldo de cada campo con su cita | Página inexistente | `QuoteSupportValidationTest.paginaInexistente` | PASA |
| Respaldo de cada campo con su cita | Valor sin página | `QuoteSupportValidationTest.valorSinPagina` | PASA |
| Respaldo de cada campo con su cita | Campo ausente no necesita cita | `QuoteSupportValidationTest.campoAusenteNoNecesitaCita` | PASA |
| Incidencias de formato como hallazgos | Fecha de emisión inexistente | `InvoiceValidatorTest.fechaDeEmisionInexistente` | PASA |

## 7. Conclusión

Build limpio (con red y offline) en verde, 249 tests sin fallos, todos los escenarios trazados a un test que pasa, todas las tareas marcadas y la validación estricta de OpenSpec pasa. Listo para la aprobación humana del resultado (paso 7).
