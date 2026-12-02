# Propuesta: add-persistence-docker

## Why

Hoy el backend procesa un PDF y olvida el resultado en cuanto responde. Eso causa tres problemas:

- **Coste.** Subir el mismo PDF dos veces paga dos veces al LLM.
- **Nada que revisar.** La revisión humana, el frontend y la evaluación necesitan documentos guardados que se puedan
  volver a consultar.
- **Datos que se pierden.** CLAUDE.md exige registrar, en cada llamada al LLM, el proveedor, el modelo, la versión del
  prompt, los tokens, la latencia y el coste. Hoy solo quedan en una línea de log.

Además, la demo solo arranca con Maven en la máquina del desarrollador. Falta la demo local con Docker Compose que
prometen el alcance y el stack del proyecto.

## What Changes

- **Persistencia en PostgreSQL** con Spring Data JPA + Hibernate. El esquema lo crea **Flyway** y Hibernate solo lo
  valida (`ddl-auto=validate`). Por cada documento completado (`Completed`: `EXTRACTED`, `UNSUPPORTED`, `AMBIGUOUS` o
  `NO_TEXT`) se guarda:
  - Tabla `document`, con los metadatos en columnas: `id` (UUID), `sha256` (único), nombre original, tamaño, páginas,
    estado, resultado, tipo y fecha de creación. El resultado completo va en una columna `jsonb`, con un **formato
    propio y versionado** (`result_format_version` = 1). No es el DTO de la API ni usa Jackson 2. Incluye
    clasificación, extracción `{value, page, quote}`, incidencias de formato, hallazgos y avisos con código y
    argumentos, y páginas con su texto.
  - Tabla `document_content`, con el PDF original en `bytea`, separada para no leerla al consultar.
  - Tabla `llm_call`: una fila por llamada, con etapa, proveedor, modelo exacto, versión del prompt, tokens, latencia
    y coste.
- **Duplicados por SHA-256.** Si el PDF ya está guardado, se devuelve el existente sin reprocesarlo y **sin llamar al
  LLM**. Si llegan dos subidas simultáneas, la restricción única decide y se devuelve el documento que quedó guardado.
  En ese caso puede haber dos llamadas al LLM: se acepta y se documenta.
- **No se guardan** los rechazos del PDF (no es PDF, cifrado…) ni los fallos del LLM. Sus respuestas de error no
  cambian.
- **Servicio de aplicación `DocumentService`** en el núcleo de `document`, sin Spring. Hace hash → busca → pipeline →
  guarda, a través del puerto `DocumentRepository`. JPA y Spring Data quedan en `document.persistence`. La llamada al
  LLM nunca se hace con una transacción abierta.
- **API:**
  - `POST /api/documents` responde **201 Created** con `Location: /api/documents/{id}` si el documento es nuevo, y
    **200** con el documento existente si es un duplicado. El cuerpo añade `id`.
  - Nuevo `GET /api/documents/{id}`: devuelve el mismo cuerpo. Los mensajes traducibles se generan en el idioma de la
    petición a partir de los códigos y argumentos guardados.
  - Un id inexistente, o que no es un UUID, da 404 `document-not-found`, con textos en es y en.
- **Demo con Docker Compose** (`compose.yaml` en la raíz):
  - **postgres:** imagen con versión fija, `healthcheck`, volumen con nombre y credenciales tomadas de `.env`.
  - **backend:** `Dockerfile` multietapa (Maven + Temurin 21 con versión fija), con `tesseract-ocr` y
    `tesseract-ocr-spa`, usuario no root y `.dockerignore`.
  - **Red:** dentro del contenedor, `SERVER_ADDRESS=0.0.0.0`; el puerto se publica solo en `127.0.0.1:8080`.
  - **Clave:** `ANTHROPIC_API_KEY` llega en tiempo de ejecución desde `.env`. Sin clave, la aplicación arranca y el
    procesado responde 503.
  - **Orden de arranque:** el backend espera a que postgres esté sano.
  - Se sube un `.env.example` sin secretos.
- **Prueba de humo** `scripts/smoke-compose.sh`, que nunca llama al LLM real ni lee el `.env` del usuario. Usa su
  propio proyecto de Compose y su propio fichero de entorno, fuerza la clave vacía y comprueba un 422,
  un 503, un documento `NO_TEXT` guardado que sobrevive al reinicio de los contenedores y un duplicado.
- **README** mínimo con cómo arrancar la demo, y `TestBackendApplication` (en test) para desarrollar sin Compose
  contra un PostgreSQL de Testcontainers efímero.
- **Tests:** el servicio se prueba con un repositorio en memoria. El repositorio, las migraciones y el extremo a
  extremo con el servidor falso de Claude usan Testcontainers PostgreSQL. **Docker pasa a ser un requisito de
  `./mvnw verify`.** Ningún test llama al LLM real.

## Capacidades afectadas

- `document-persistence` (**nueva**): esquema con Flyway, qué se guarda, formato del resultado, llamadas al LLM,
  unicidad, servicio de aplicación, duplicados, carreras, qué no se guarda, transacciones y arquitectura.
- `local-deployment` (**nueva**): servicio postgres, imagen del backend, red, clave, orden de arranque, secretos y
  prueba de humo.
- `document-api`:
  - `MODIFIED` «Endpoint de procesamiento de documentos»: 201 con `Location` e `id`.
  - `RENAMED` + `MODIFIED`: «Estados de negocio con 200» pasa a «Estados de negocio sin error HTTP», con 201.
  - `MODIFIED` «Cabeceras de idioma», «Contenido que no se traduce» y «Extremo a extremo con el servidor falso»: sus
    escenarios de subida pasan a 201, y el extremo a extremo comprueba también la base de datos y el duplicado.
  - `MODIFIED` «Tablas de mensajes es y en»: 23 `type` (se añade `document-not-found`) y 63 claves.
  - `MODIFIED` «Mensajes de hallazgos y avisos en el idioma de la respuesta»: se aplica a cada respuesta con un
    documento (201 o 200, de `POST` o de `GET`), no solo a la 200. Sus 6 escenarios no cambian.
  - `ADDED`: «Subida de un documento ya guardado», «Consulta de un documento guardado», «Documento no encontrado» y
    «Métodos de la ruta de un documento».
- `document-pipeline`, `pdf-text-extraction`, `extraction-schema`, `field-validation`, `document-classification`,
  `claude-extraction` y `claude-classification` no cambian. `DocumentPipeline` sigue igual y sin Spring.

## Decisiones del usuario recogidas

1. Un duplicado por SHA-256 devuelve el existente sin volver a llamar al LLM.
2. No se guardan los rechazos ni los fallos del LLM, y sus respuestas de error no cambian.
3. ORM: Spring Data JPA + Hibernate, Flyway para las migraciones y `ddl-auto=validate`.
4. Sin empresas, consultas por NIF ni MCP en este proyecto.

## Decisiones que el usuario debe confirmar

1. **Docker es obligatorio para `./mvnw verify`** (decisión 9 del diseño). Recomendado: sí. Al añadir JPA, todos los
   tests con el contexto completo de Spring necesitan una base de datos. La alternativa, una etiqueta `db` y un perfil
   `-Pdb`, obliga a desactivar JPA en cada test de contexto completo, y el build normal dejaría de probar el cableado
   real.
2. **Se guarda el texto de cada página** dentro del `jsonb` (decisión 3). Recomendado: sí. Permite reconstruir el
   resultado exacto sin volver a pasar el OCR, y la revisión humana lo necesitará para comprobar las citas de los
   campos corregidos. No expone nada que no esté ya en el PDF guardado, y la API sigue sin devolverlo.
3. **README mínimo en este cambio** (tarea 8.1). Recomendado: sí. Unas 30 líneas: requisitos, `.env`,
   `docker compose up --build`, un `curl` de ejemplo, cómo parar y borrar los datos, y el aviso de coste.

## Qué queda fuera

- Empresas, consultas por NIF y MCP: irán en otro proyecto.
- Revisión humana y edición de campos.
- Listados, búsqueda y paginación de documentos.
- Descargar el PDF original por la API (se guarda, pero no se expone).
- Reprocesar un documento ya guardado: un resultado `NO_TEXT` o `AMBIGUOUS` se queda como está.
- Guardar los rechazos, los fallos del LLM o las llamadas de una subida que pierde una carrera.
- Frontend.
- Publicar el puerto de PostgreSQL en el host, copias de seguridad y monitorización.
- Despliegue cloud, Kubernetes, autenticación y CI/CD.
