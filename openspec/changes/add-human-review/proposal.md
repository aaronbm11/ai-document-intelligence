# Propuesta: add-human-review

## Why

El sistema ya marca los documentos dudosos con `NEEDS_REVIEW`, pero nadie puede hacer nada con ellos:

- **No se encuentran.** Solo se puede consultar un documento si ya se conoce su id.
- **No se puede comparar con el papel.** El PDF está guardado, pero no se puede descargar.
- **No se pueden arreglar.** Un total mal leído se queda mal para siempre.

La revisión humana es parte del alcance del proyecto y el frontend del cambio siguiente necesita esta API.

## What Changes

- **Estado de revisión** de cada documento, separado del estado del procesado: `NOT_REQUIRED`, `PENDING`, `APPROVED` o
  `REJECTED`. `APPROVED` y `REJECTED` son finales.
- **Corregir** (`POST /api/documents/{id}/review/corrections`): cambiar o vaciar cualquier campo por su ruta, y añadir o
  borrar líneas y entradas de IVA. Los cambios de una petición se aplican todos o ninguno. Después se repiten las
  validaciones de Java, sin llamar al LLM.
- **Aprobar** (`…/review/approval`): si quedan errores, exige un motivo. Sin errores, el motivo es opcional.
- **Rechazar** (`…/review/rejection`): siempre con motivo. Es lo único posible en un documento sin extracción.
- **El original no se toca.** Lo que extrajo Claude sigue igual en la base de datos y en la respuesta. Las correcciones
  se guardan aparte, con el valor anterior, el nuevo, el nombre y la fecha.
- **Una corrección humana no necesita cita.** El campo corregido queda con `page` y `quote` a `null`, aparece en
  `correctedPaths` y no produce `SIN_RESPALDO`. El resto de reglas se le aplica igual.
- **Dos personas a la vez no se pisan.** Cada acción lleva la `version` que la persona estaba viendo; si ya no es la
  actual, la respuesta es 409.
- **Lista** (`GET /api/documents`): paginada, con filtro por estado de revisión. A petición del usuario, cada elemento
  incluye los modelos de IA que procesaron el documento: etapa, proveedor y modelo exacto de cada llamada.
- **PDF** (`GET /api/documents/{id}/content`): el original, con cabeceras seguras y el nombre saneado.
- **Respuesta de un documento:** gana el campo `review`, con el estado, los datos actuales y el historial. Los campos que
  ya existían no cambian.
- **Base de datos:** migración `V2`. Los documentos ya guardados quedan pendientes si necesitaban revisión.

**Nadie comprueba el nombre de quien revisa.** Es un texto escrito a mano: sirve para orientarse en una demo local, no
como prueba de quién hizo qué.

## Capacidades afectadas

- **Nueva:** `document-review`, con los estados, las correcciones, la aprobación, el rechazo y el historial.
- **Modificadas:**
  - `document-api`: rutas nuevas, campo `review`, 7 errores nuevos y `GET /api/documents`, que antes daba 405.
  - `document-persistence`: migración `V2`, acciones de revisión, lista con sus modelos y lectura del PDF.
  - `field-validation`: los campos corregidos por una persona no necesitan cita.
  - `local-deployment`: la prueba de humo rechaza `blanco.pdf`, descarga su PDF y usa el puerto 18080, para poder
    ejecutarla sin parar la demo.

## Fuera de este cambio

- El frontend, que va en el cambio siguiente.
- Login, usuarios y permisos.
- Reabrir un documento aprobado o rechazado.
- Volver a extraer o reclasificar con el LLM.
- Rellenar a mano un documento sin extracción.
- Búsqueda por texto, otros filtros y otros órdenes de la lista, también por modelo. La comparación de modelos va en el
  cambio de evaluación.
- Borrar documentos y exportar datos.
- Empresas, catálogo de NIF y MCP.

## Impacto

- **Código:** `review` (lógica sin Spring), `validation` (rutas corregidas) y `document` (API, persistencia y
  configuración). No cambian `processing`, `extraction` ni los prompts.
- **Dependencias:** `spring-boot-starter-validation`, con la versión de Spring Boot, para validar los cuerpos JSON.
- **Compatibilidad:** la respuesta solo añade `review`. `GET /api/documents` pasa de 405 a 200.
- **Actualizar una demo con datos:** la migración es automática, pero la imagen anterior no puede guardar documentos
  después. El README explica cómo hacer antes una copia con `pg_dump`.
- **Coste:** ninguno. Revisar no llama al LLM.
