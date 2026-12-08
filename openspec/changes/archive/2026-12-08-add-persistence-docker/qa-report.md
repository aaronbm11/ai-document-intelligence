# Informe de QA: add-persistence-docker

- Fecha: 2026-12-02
- Rama: `change/add-persistence-docker` (código sin commitear, después de las 3 mejoras posteriores a la aprobación del code-reviewer)
- Evaluación con LLM: no aplica (el cambio no toca prompts, modelos ni llamadas). No se ha hecho ninguna llamada real al LLM. `.env` no se ha leído ni se ha pasado a Compose (solo `stat -c %Y`: 1796080369 al principio y al final).

## Veredicto

**LISTO**, con dos observaciones que no bloquean (ver el final):

- builds verdes en los dos perfiles (806 y 807 tests, 0 fallos, 0 errores y 0 omitidos);
- 88 de 88 escenarios con test;
- 17 de 17 tareas marcadas;
- `openspec validate --strict` pasa;
- el script de humo pasa completo y limpia bien al interrumpirlo;
- la persistencia real funciona con PostgreSQL y aguanta un `down`/`up`;
- no aparecen secretos y el backend corre sin root.

## 1. Build y tests (desde `backend/`)

| Comando | Resultado | Tests | Fallos | Errores | Omitidos |
|---------|-----------|-------|--------|---------|----------|
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify` | BUILD SUCCESS (exit 0, 32,2 s) | 806 | 0 | 0 | 0 |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify -Pocr` | BUILD SUCCESS (exit 0, 31,9 s) | 807 | 0 | 0 | 0 |

- Los números coinciden con los esperados (806 y 807). El test de más con `-Pocr` es `TesseractRealOcrTest` (grupo `ocr`).
- **Tests `llm`:** solo llevan `@Tag("llm")` `ClaudeLiveSmokeTest` y `ClaudeClassifierLiveSmokeTest`, y el `pom.xml` excluye `llm` en los dos perfiles. No hay ningún informe suyo en `target/surefire-reports` (85 XML sin `-Pocr` y 86 con `-Pocr`).
- **`sk-ant`:** aparece 0 veces en los dos logs de build.
- **Trazas en el log del build:** el único stack trace (122 líneas `at …`, en los dos perfiles) viene de `MismatchedSchemaTest`. Es el escenario «Esquema que no coincide con las entidades», que hace fallar el arranque a propósito, y Spring Boot registra el fallo con su `ERROR o.s.boot.SpringApplication : Application run failed`. La causa raíz, copiada literalmente, es:
  `Caused by: org.hibernate.tool.schema.spi.SchemaManagementException: Schema validation: missing column [prompt_version] in table [llm_call]`.
  El trace no contiene secretos ni texto de documentos. Ver la observación 1.

## 2. Matriz de trazabilidad

Hay 88 `#### Scenario` en los tres deltas, que suman 33 requisitos:

- `document-api`: 36 escenarios, 11 requisitos;
- `document-persistence`: 34 escenarios, 14 requisitos;
- `local-deployment`: 18 escenarios, 8 requisitos.

Todos tienen al menos una cita exacta, en una sola línea: `Spec: <capacidad> / Requirement: <requisito> / Scenario: <escenario>`. Todas las clases citadas aparecen en surefire, en los dos perfiles, con 0 fallos y 0 errores. Los escenarios que cubre `scripts/smoke-compose.sh` pasaron en la ejecución completa del punto 4. **No falta ningún escenario.**

| # | Capacidad | Requisito | Escenario | Test(s) | Estado |
|---|-----------|-----------|-----------|---------|--------|
| 1 | document-api | Endpoint de procesamiento de documentos | Factura válida | DocumentControllerTest | Pasa |
| 2 | document-api | Estados de negocio sin error HTTP | Contrato no soportado | DocumentControllerTest | Pasa |
| 3 | document-api | Estados de negocio sin error HTTP | Documento ambiguo | DocumentControllerTest | Pasa |
| 4 | document-api | Estados de negocio sin error HTTP | Documento sin texto | DocumentControllerTest | Pasa |
| 5 | document-api | Extremo a extremo con el servidor falso | Factura de principio a fin | EndToEndWithFakeApiTest | Pasa |
| 6 | document-api | Extremo a extremo con el servidor falso | Segunda subida y consulta sin llamar al servidor falso | EndToEndWithFakeApiTest | Pasa |
| 7 | document-api | Cabeceras de idioma | Respuesta 201 en inglés | DocumentControllerTest | Pasa |
| 8 | document-api | Cabeceras de idioma | Respuesta 200 en inglés | DocumentControllerTest | Pasa |
| 9 | document-api | Cabeceras de idioma | Consulta en inglés | DocumentControllerTest | Pasa |
| 10 | document-api | Cabeceras de idioma | Error sin cabecera | DocumentControllerTest | Pasa |
| 11 | document-api | Cabeceras de idioma | Idioma no admitido | DocumentControllerTest | Pasa |
| 12 | document-api | Contenido que no se traduce | Mismo cuerpo salvo los mensajes | DocumentControllerTest | Pasa |
| 13 | document-api | Contenido que no se traduce | Motivo de un documento no soportado | DocumentControllerTest | Pasa |
| 14 | document-api | Contenido que no se traduce | Extensiones de los errores sin traducir | DocumentControllerTest | Pasa |
| 15 | document-api | Tablas de mensajes es y en | Mismas claves y ningún texto en blanco | ProblemMessagesTest | Pasa |
| 16 | document-api | Tablas de mensajes es y en | Una clave por cada type y por cada código | ProblemMessagesTest | Pasa |
| 17 | document-api | Tablas de mensajes es y en | Plantillas que conservan sus argumentos | ProblemMessagesTest | Pasa |
| 18 | document-api | Tablas de mensajes es y en | Caracteres no ASCII | ProblemMessagesTest | Pasa |
| 19 | document-api | Tablas de mensajes es y en | Configuración del MessageSource | ProblemMessagesTest | Pasa |
| 20 | document-api | Tablas de mensajes es y en | El español no depende del idioma del sistema | ProblemMessagesTest | Pasa |
| 21 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Hallazgo con argumentos en los dos idiomas | DocumentControllerTest | Pasa |
| 22 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Aviso con página sin el detalle del OCR | DocumentControllerTest | Pasa |
| 23 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Detalle del OCR solo en el log | DocumentControllerTest | Pasa |
| 24 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Argumento con comillas simples y llaves | DocumentControllerTest | Pasa |
| 25 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Números sin separadores ni redondeo | ApiMessagesTest | Pasa |
| 26 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Hallazgo sin argumentos | DocumentControllerTest | Pasa |
| 27 | document-api | Subida de un documento ya guardado | La misma factura con otro nombre | DocumentControllerTest | Pasa |
| 28 | document-api | Subida de un documento ya guardado | Duplicado pedido en otro idioma | DocumentControllerTest | Pasa |
| 29 | document-api | Consulta de un documento guardado | Consulta tras la subida | DocumentControllerTest | Pasa |
| 30 | document-api | Consulta de un documento guardado | Consulta en otro idioma | DocumentControllerTest | Pasa |
| 31 | document-api | Documento no encontrado | Id inexistente | DocumentControllerTest | Pasa |
| 32 | document-api | Documento no encontrado | Id que no es un UUID | DocumentControllerTest | Pasa |
| 33 | document-api | Documento no encontrado | Id inexistente en inglés | DocumentControllerTest | Pasa |
| 34 | document-api | Métodos de la ruta de un documento | Método no permitido en un documento | DocumentControllerTest | Pasa |
| 35 | document-api | Métodos de la ruta de un documento | Formato no admitido en la consulta | DocumentControllerTest | Pasa |
| 36 | document-api | Métodos de la ruta de un documento | La colección sigue sin GET | DocumentControllerTest | Pasa |
| 37 | document-persistence | Esquema creado por Flyway | Migración sobre una base vacía | SchemaMigrationTest | Pasa |
| 38 | document-persistence | Esquema creado por Flyway | Configuración de JPA | SchemaMigrationTest | Pasa |
| 39 | document-persistence | Esquema creado por Flyway | Esquema que no coincide con las entidades | MismatchedSchemaTest | Pasa |
| 40 | document-persistence | Datos del documento guardado | Factura guardada | JpaDocumentRepositoryTest | Pasa |
| 41 | document-persistence | Datos del documento guardado | Documento ambiguo sin nombre | JpaDocumentRepositoryTest | Pasa |
| 42 | document-persistence | Formato del resultado guardado | Factura con total incoherente | JpaDocumentRepositoryTest | Pasa |
| 43 | document-persistence | Formato del resultado guardado | Páginas, avisos e incidencias de formato | JpaDocumentRepositoryTest | Pasa |
| 44 | document-persistence | Formato del resultado guardado | Albarán con número y booleano | JpaDocumentRepositoryTest | Pasa |
| 45 | document-persistence | Formato del resultado guardado | Documento sin texto | JpaDocumentRepositoryTest | Pasa |
| 46 | document-persistence | Formato del resultado guardado | Versión de formato desconocida | JpaDocumentRepositoryTest | Pasa |
| 47 | document-persistence | Formato del resultado guardado | Propiedad desconocida en el resultado | JpaDocumentRepositoryTest | Pasa |
| 48 | document-persistence | Formato del resultado guardado | Propiedad obligatoria ausente en el resultado | JpaDocumentRepositoryTest | Pasa |
| 49 | document-persistence | Lectura sin pérdida | Ida y vuelta de cada tipo de resultado | JpaDocumentRepositoryTest | Pasa |
| 50 | document-persistence | Lectura sin pérdida | Importe con muchas cifras | JpaDocumentRepositoryTest | Pasa |
| 51 | document-persistence | Lectura sin pérdida | Documento inexistente | JpaDocumentRepositoryTest | Pasa |
| 52 | document-persistence | Llamadas al LLM guardadas | Clasificación y extracción | JpaDocumentRepositoryTest | Pasa |
| 53 | document-persistence | Llamadas al LLM guardadas | Coste desconocido | JpaDocumentRepositoryTest | Pasa |
| 54 | document-persistence | Llamadas al LLM guardadas | Sin llamadas | JpaDocumentRepositoryTest | Pasa |
| 55 | document-persistence | Un documento por SHA-256 | Mismo hash con otro id | JpaDocumentRepositoryTest | Pasa |
| 56 | document-persistence | Un documento por SHA-256 | Mismo id con otro hash | JpaDocumentRepositoryTest | Pasa |
| 57 | document-persistence | Documento nuevo válido | Valores no válidos | NewDocumentTest | Pasa |
| 58 | document-persistence | Documento nuevo válido | Copia del contenido | NewDocumentTest | Pasa |
| 59 | document-persistence | Subida de un documento nuevo | Primera subida de la factura | DocumentServiceTest | Pasa |
| 60 | document-persistence | Subida de un documento nuevo | Dos documentos distintos | DocumentServiceTest | Pasa |
| 61 | document-persistence | Duplicado sin reprocesar | Misma factura con otro nombre | DocumentServiceTest | Pasa |
| 62 | document-persistence | Duplicado sin reprocesar | Duplicado sin volver a pasar el OCR | DocumentServiceTest | Pasa |
| 63 | document-persistence | Carrera entre dos subidas | Otra subida guarda primero | DocumentServiceTest | Pasa |
| 64 | document-persistence | Carrera entre dos subidas | Duplicado que no aparece | DocumentServiceTest | Pasa |
| 65 | document-persistence | Rechazos y fallos sin guardar | Fichero que no es PDF | DocumentServiceTest | Pasa |
| 66 | document-persistence | Rechazos y fallos sin guardar | Fallo del LLM y nuevo intento | DocumentServiceTest | Pasa |
| 67 | document-persistence | Rechazos y fallos sin guardar | Sin clave no se guarda nada | NoApiKeyTest | Pasa |
| 68 | document-persistence | Sin transacción durante el LLM | Clasificación fuera de transacción | NoTransactionDuringLlmTest | Pasa |
| 69 | document-persistence | Registro del servicio sin datos del documento | Log de una subida y su duplicado | DocumentServiceTest | Pasa |
| 70 | document-persistence | Arquitectura de la persistencia | Reglas de arquitectura de la persistencia | ArchitectureTest | Pasa |
| 71 | local-deployment | Servicio PostgreSQL | Definición del servicio postgres | LocalDeploymentFilesTest | Pasa |
| 72 | local-deployment | Servicio PostgreSQL | Falta la contraseña de la base de datos | smoke-compose.sh | Pasa (humo) |
| 73 | local-deployment | Imagen del backend | Contenido del Dockerfile | LocalDeploymentFilesTest | Pasa |
| 74 | local-deployment | Imagen del backend | Ficheros excluidos del contexto de construcción | LocalDeploymentFilesTest | Pasa |
| 75 | local-deployment | Imagen del backend | Tesseract y usuario en el contenedor | smoke-compose.sh | Pasa (humo) |
| 76 | local-deployment | Red de la demo | Puerto y dirección en los ficheros | LocalDeploymentFilesTest | Pasa |
| 77 | local-deployment | Red de la demo | Puerto publicado solo en local | smoke-compose.sh | Pasa (humo) |
| 78 | local-deployment | Clave del LLM en tiempo de ejecución | Clave en compose.yaml | LocalDeploymentFilesTest | Pasa |
| 79 | local-deployment | Clave del LLM en tiempo de ejecución | Demo sin clave | smoke-compose.sh | Pasa (humo) |
| 80 | local-deployment | Clave del LLM en tiempo de ejecución | Clave de .env ignorada por la prueba de humo | smoke-compose.sh | Pasa (humo) |
| 81 | local-deployment | Orden de arranque y conexión a la base de datos | Dependencia y conexión en compose.yaml | LocalDeploymentFilesTest | Pasa |
| 82 | local-deployment | Secretos fuera del repositorio y de la imagen | .env.example y .gitignore | LocalDeploymentFilesTest | Pasa |
| 83 | local-deployment | Secretos fuera del repositorio y de la imagen | Imagen y logs sin secretos | smoke-compose.sh | Pasa (humo) |
| 84 | local-deployment | Datos de la demo tras reiniciar | Documento sin texto tras recrear los contenedores | smoke-compose.sh | Pasa (humo) |
| 85 | local-deployment | Prueba de humo sin LLM real | Fichero que no es PDF en la demo | smoke-compose.sh | Pasa (humo) |
| 86 | local-deployment | Prueba de humo sin LLM real | Limpieza al terminar | smoke-compose.sh | Pasa (humo) |
| 87 | local-deployment | Prueba de humo sin LLM real | Sin nombres de contenedor fijos | LocalDeploymentFilesTest | Pasa |
| 88 | local-deployment | Prueba de humo sin LLM real | PDF de la prueba de humo | SmokePdfsTest | Pasa |

## 3. Tareas y spec

- `tasks.md`: 17 de 17 tareas marcadas `[x]` (de la 1.1 a la 8.4) y 0 sin marcar.
- `bash -ilc 'openspec validate add-persistence-docker --strict'`: `Change 'add-persistence-docker' is valid` (exit 0).

## 4. Script de humo (`scripts/smoke-compose.sh`)

| Ejecución | Exit | Tiempo total | Contenedores `docintel-smoke` después | Volumen `docintel-smoke_pgdata` después | mtime de `.env` |
|-----------|------|--------------|----------------------------|------------------------------|---------------|
| Completa | 0 | 23,9 s (imagen en caché) | vacío | vacío | sin cambios |
| `timeout -s INT 20` | 124 | 22,9 s | vacío | vacío | sin cambios |

- La ejecución completa recorre todas las comprobaciones, de `OK: sin POSTGRES_PASSWORD…` a `OK: ni la imagen, ni su historial, ni los logs contienen secretos`. Termina con `Prueba de humo superada` y `Limpieza: down -v del proyecto docintel-smoke`.
- La ejecución interrumpida recibió el SIGINT durante `Recreando los contenedores (down sin -v y up -d)...`, después de crear el documento. Imprimió `Interrumpida` y después `Limpieza: down -v del proyecto docintel-smoke`.
- No quedan ficheros `mktemp` en `/tmp`.
- **Líneas con `docker compose`:** son dos (`grep -n 'docker compose'`) y las dos llevan `--env-file`:
  - la 45, la función `compose`, con `--env-file "$TMP_ENV"`;
  - la 106, la comprobación de la contraseña, con `--env-file /dev/null`.

  `grep -v -- '--env-file'` no devuelve nada.
- **Margen del `timeout`:** la ejecución completa tarda menos de unos 25 s (23,9 s), así que el margen de la prueba con `timeout 20` es justo. Ver la observación 2.

## 5. Escenario de la contraseña

`env -u POSTGRES_PASSWORD POSTGRES_DB=docintel POSTGRES_USER=docintel docker compose -f compose.yaml --env-file /dev/null config` sale con **exit 1** y esta salida de error:

```
error while interpolating services.backend.environment.SPRING_DATASOURCE_PASSWORD: required variable POSTGRES_PASSWORD is missing a value: falta POSTGRES_PASSWORD
error while interpolating services.postgres.environment.POSTGRES_PASSWORD: required variable POSTGRES_PASSWORD is missing a value: falta POSTGRES_PASSWORD (defínela en .env)
```

## 6. Persistencia real (proyecto `-p docintel-qa`, sin LLM)

Se usó un fichero de entorno temporal (en el scratchpad y con permisos 600) con contraseña aleatoria (`openssl rand -hex 16`) y `ANTHROPIC_API_KEY=` vacía. También se exportó vacía en el shell.

1. `up --build -d`: exit 0, y el backend responde en unos 8 s. Dentro del contenedor la clave está vacía.
2. `POST blanco.pdf` devuelve **201** con `Location: /api/documents/6754957a-1790-4a1e-ac05-6ed825dad158`, `outcome=NO_TEXT` y 0 llamadas al LLM.
3. `GET` del id:
   - con `Accept-Language: es`: **200**, `Content-Language: es`, «El OCR no reconoció texto en la página 1.»;
   - con `Accept-Language: en`: **200**, `Content-Language: en`, «OCR found no text on page 1.».
4. Segunda subida, con otro nombre de fichero: **200** con el mismo id y `NO_TEXT`.
5. Consulta con `docker compose exec postgres psql`:
   - `document` tiene 1 fila, con el `sha256` igual a `sha256sum` del PDF (`b327d283…b39d`) y `outcome=NO_TEXT`;
   - `document_content` tiene 1 fila, con `octet_length(content)=595`, igual que `stat -c %s scripts/smoke/blanco.pdf`;
   - `llm_call` tiene 0 filas;
   - `flyway_schema_history` contiene `1|create document tables|t`.
6. `down` sin `-v` (exit 0): el volumen `docintel-qa_pgdata` sigue ahí. Después `up -d` (exit 0) y `GET` devuelve **200** con el mismo id y `NO_TEXT`. `count(*)` de `document` sigue siendo 1.
7. `down -v --remove-orphans` (exit 0) y borrado del fichero temporal. No quedan contenedores, volúmenes ni redes `docintel-qa`. También se eliminó la imagen `docintel-qa-backend` que se construyó para esta prueba.

## 7. Seguridad

- **`sk-ant`:** 0 apariciones en los logs de los dos builds, en las salidas de las dos ejecuciones del script de humo y en los logs de los contenedores de `docintel-qa`. Los logs de los contenedores del proyecto `docintel-smoke` los revisa el propio script (paso «Imagen y logs sin secretos», OK).
- **Contraseña de `docintel-qa`:** 0 apariciones en los logs de los contenedores y en `docker history --no-trunc`.
- **Imagen:**
  - `docker history --no-trunc`: 0 coincidencias de `sk-ant`, `ANTHROPIC` o `PASSWORD`;
  - `Config.Env` solo contiene `PATH`, `JAVA_HOME`, `LANG`, `LANGUAGE`, `LC_ALL` y `JAVA_VERSION`.
- **Usuario no root:** `Config.User=10001` y `id` dentro del contenedor da `uid=10001(docintel) gid=10001(docintel)`. El script de humo también comprueba `id -u != 0`.
- **Logs de los contenedores:**
  - 0 trazas;
  - 0 nombres de fichero (`blanco`, `otro.pdf`, `factura`);
  - 0 textos de documento;
  - los únicos `WARN` son los esperados de `ClaudeConfiguration` («ANTHROPIC_API_KEY no está definida…»).
- **Logs del build:** la única traza es la de `MismatchedSchemaTest` (observación 1).

## Observaciones (no bloquean)

1. **Traza esperada en el log del build.** El arranque fallido provocado por `MismatchedSchemaTest` deja en la salida de `./mvnw verify` un stack trace completo de unas 120 líneas, que escribe Spring Boot (`Application run failed`). Es el comportamiento que pide el escenario y no contiene datos sensibles. Si se quiere que el log del build quede limpio, el test podría silenciar el logger `org.springframework.boot.SpringApplication`, pero eso sería un cambio aparte.
2. **Margen de la prueba con `timeout`.** La ejecución completa tardó 23,9 s con la imagen en caché. En una máquina más rápida, `timeout -s INT 20` podría llegar después del final del script: saldría con 0 en lugar de 124, y la prueba de la interrupción no comprobaría nada. Para que no dependa de la máquina, conviene un `timeout` más corto, por ejemplo de 10 a 12 s, que cae en el arranque o en las primeras comprobaciones.

## Estado de Docker al terminar

Sin contenedores, volúmenes ni redes de `docintel-smoke` o `docintel-qa`, y sin contenedores de Testcontainers. Solo queda la imagen `docintel-smoke-backend:latest`, que ya estaba antes y que el script reutiliza como caché.

## Anexo (sesión principal): ajuste del tiempo de interrupción

Tras la observación 2, la tarea 7.3 y el escenario «Limpieza al terminar» pasan de `timeout -s INT 20` a `12`.
Con 12 s, el script no tiene margen para terminar antes de la señal. La redacción pasa a «la interrumpe con la demo ya
lanzada».

Verificación con `timeout -s INT 12 scripts/smoke-compose.sh`:
- **Salida:** exit 124. La señal llegó durante `up --build -d` e imprimió `Interrumpida` y `Limpieza: down -v del
  proyecto docintel-smoke`.
- **Limpieza:** las dos órdenes salen vacías.
- **Resto:** `sk-ant` aparece 0 veces y el mtime de `.env` no cambia.
