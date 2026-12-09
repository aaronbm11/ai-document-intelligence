# Informe de QA: add-web-ui

- **Fecha:** 2026-12-09
- **Rama:** `change/add-web-ui`, commit `de8e4cf`, árbol limpio
- **Veredicto:** **LISTO**. Pendiente a propósito: la tarea 6.3, por la parte de `CLAUDE.md`, que decide el usuario.
- **Coste de LLM:** 0. No se ha hecho ninguna llamada real: los tests usan respuestas grabadas o el LLM falso, y la prueba de humo y la actualización usan una clave vacía. El cambio no toca prompts, así que no hay evaluación con LLM.

## 1. Builds y tests

| Orden (desde) | Resultado |
|---|---|
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify` (backend/) | `Tests run: 992, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify -Pocr` (backend/) | `Tests run: 993, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` |
| Tests `llm` | Ninguno: `ClaudeLiveSmokeTest` y `ClaudeClassifierLiveSmokeTest` no aparecen en ningún log (`excludedGroups` `ocr,llm` y `llm`) |
| `npm ci` (frontend/) | Sale con 0, `found 0 vulnerabilities` |
| `npm run check` (frontend/) | Sale con 0. `Test Files 16 passed (16)`, `Tests 598 passed (598)`; `oxlint --deny-warnings` sin avisos. `vite build` solo avisa del tamaño del bloque (`Adjust chunk size limit for this warning via build.chunkSizeWarningLimit.`), que no es un error |
| `npm audit` (frontend/) | `found 0 vulnerabilities` |
| `scripts/e2e.sh` | `31 passed (2.9m)`: 26 en Chromium y 5 en Firefox. Sale con 0 en 192 s y la limpieza deja Docker vacío |
| `scripts/e2e-selftest.sh` | Sale con 0 en 219 s: «con otra clave aborta antes de enviar ningún PDF», «interrumpida con los contenedores en marcha, lo borra todo» y «tras una ejecución completa, lo borra todo» |

## 2. Trazabilidad

Cada uno de los 141 escenarios tiene al menos un test o una comprobación de script que lo cita con `Spec: <capacidad> / Requirement: <req> / Scenario: <esc>`, con el requisito exacto. **No falta ninguno.** Hay 817 citas en total y ninguna apunta a un escenario que no existe. Todas las suites que contienen las citas se han ejecutado en este informe y pasan. Los escenarios de `local-deployment` que solo cita `smoke-compose.sh` pasan en la prueba de humo del punto 4.

| # | Capacidad | Requisito | Escenario | Fichero(s) | Suite | Estado |
|---|---|---|---|---|---|---|
| 1 | local-deployment | Puerto propio de la prueba de humo | Ficheros de la prueba de humo | `LocalDeploymentFilesTest.java` | Maven | Pasa |
| 2 | local-deployment | Puerto propio de la prueba de humo | Prueba de humo con la demo en marcha | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 3 | local-deployment | Imagen de la web | Contenido del Dockerfile de la web | `LocalDeploymentFilesTest.java` | Maven | Pasa |
| 4 | local-deployment | Servicio web en la demo | Definición del servicio web | `LocalDeploymentFilesTest.java` | Maven | Pasa |
| 5 | local-deployment | Proxy de la API en el mismo origen | Errores del backend a través de la web | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 6 | local-deployment | Proxy de la API en el mismo origen | Flujo de eventos a través de la web | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 7 | local-deployment | Proxy de la API en el mismo origen | Configuración del proxy | `LocalDeploymentFilesTest.java` | Maven | Pasa |
| 8 | local-deployment | Proxy de la API en el mismo origen | Backend recreado con la web en marcha | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 9 | local-deployment | Peticiones de otras webs | Nombre de host ajeno | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 10 | local-deployment | Peticiones de otras webs | Envío desde otra página | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 11 | local-deployment | Rutas y caché de la web | Páginas y ficheros | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 12 | local-deployment | Cabeceras de seguridad de la web | Cabeceras de cada tipo de respuesta | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 13 | local-deployment | Web sin secretos | Imagen y ficheros servidos | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 14 | local-deployment | Actualizar una demo sin web | De la demo sin web a la demo con web | `smoke-compose.sh` | smoke-compose.sh | Pasa |
| 15 | local-deployment | Entorno de extremo a extremo sin LLM real | Barreras contra el gasto | `e2e-selftest.sh`, `e2e.sh` | e2e.sh / e2e-selftest.sh | Pasa |
| 16 | local-deployment | Entorno de extremo a extremo sin LLM real | Ficheros del entorno | `LocalDeploymentFilesTest.java` | Maven | Pasa |
| 17 | local-deployment | Entorno de extremo a extremo sin LLM real | Limpieza del entorno | `e2e-selftest.sh`, `e2e.sh` | e2e.sh / e2e-selftest.sh | Pasa |
| 18 | web-app | Contrato con la API | Ficheros al día con el backend | `ApiContractFilesTest.java` | Maven | Pasa |
| 19 | web-app | Contrato con la API | Esquemas que aceptan las respuestas reales | `contract.test.ts` | Vitest | Pasa |
| 20 | web-app | Contrato con la API | Catálogo igual en los dos lados | `contract.test.ts` | Vitest | Pasa |
| 21 | web-app | Errores de la API | Problem Details | `DocumentPage.test.tsx` | Vitest | Pasa |
| 22 | web-app | Errores de la API | Servidor parado | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 23 | web-app | Errores de la API | Respuesta fuera del contrato | `DocumentPage.test.tsx` | Vitest | Pasa |
| 24 | web-app | Errores de la API | Claves que aún no conoce | `DocumentPage.test.tsx` | Vitest | Pasa |
| 25 | web-app | Idioma de la interfaz | Idioma inicial | `app.test.tsx` | Vitest | Pasa |
| 26 | web-app | Idioma de la interfaz | Cambiar de idioma en un documento | `DocumentPage.test.tsx` | Vitest | Pasa |
| 27 | web-app | Tablas de textos de la interfaz | Mismas claves y parámetros | `translate.test.ts` | Vitest | Pasa |
| 28 | web-app | Formato de números e importes | Importes en los dos idiomas | `formats.test.ts` | Vitest | Pasa |
| 29 | web-app | Formato de números e importes | Cantidades, porcentajes y costes | `formats.test.ts` | Vitest | Pasa |
| 30 | web-app | Formato de números e importes | Cifras en los mensajes de los hallazgos | `formats.test.ts` | Vitest | Pasa |
| 31 | web-app | Formato de fechas | Fecha de factura en otra zona horaria | `formats.test.ts` | Vitest | Pasa |
| 32 | web-app | Rutas de la web | Navegar y ruta desconocida | `app.test.tsx` | Vitest | Pasa |
| 33 | web-app | Tema claro y oscuro | Tema recordado | `tema.spec.ts` | Playwright (e2e.sh) | Pasa |
| 34 | web-app | Accesibilidad | Sin infracciones automáticas | `accesibilidad.spec.ts` | Playwright (e2e.sh) | Pasa |
| 35 | web-app | Accesibilidad | Recorrido con el teclado | `accesibilidad.spec.ts` | Playwright (e2e.sh) | Pasa |
| 36 | web-app | Accesibilidad | Movimiento reducido | `subida.spec.ts` | Playwright (e2e.sh) | Pasa |
| 37 | web-app | Contenido que no es de confianza | HTML dentro de una factura | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 38 | web-app | Sin terceros ni datos guardados en el navegador | Peticiones y almacenamiento del recorrido completo | `revision.spec.ts` | Playwright (e2e.sh) | Pasa |
| 39 | web-app | Pantallas estrechas | Teléfono de 360 px | `accesibilidad.spec.ts` | Playwright (e2e.sh) | Pasa |
| 40 | web-app | Servidor de desarrollo | Destino del proxy | `vite.config.test.ts` | Vitest | Pasa |
| 41 | web-document-list | Datos de cada documento | Documentos distintos | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 42 | web-document-list | Abrir un documento | Ida y vuelta | `DocumentPage.test.tsx` | Vitest | Pasa |
| 43 | web-document-list | Filtro por estado de revisión | Filtrar y compartir la URL | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 44 | web-document-list | Filtro por estado de revisión | Parámetros no válidos en la URL | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 45 | web-document-list | Paginación | Segunda página | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 46 | web-document-list | Paginación | Página que ya no existe | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 47 | web-document-list | Paginación | Página por encima del máximo de la API | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 48 | web-document-list | Lista vacía y carga | Dos vacíos distintos | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 49 | web-document-list | Lista vacía y carga | Cambio de página sin saltos | `DocumentsPage.test.tsx` | Vitest | Pasa |
| 50 | web-document-list | Lista contra el backend real | Documento pendiente en la web real | `lista.spec.ts` | Playwright (e2e.sh) | Pasa |
| 51 | web-review | PDF junto a los datos | Escritorio y teléfono | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 52 | web-review | PDF junto a los datos | Recorrer un PDF de 3 páginas | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 53 | web-review | PDF junto a los datos | PDF que no llega | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 54 | web-review | Todos los campos del documento | Factura y albarán completos | `DocumentPage.test.tsx` | Vitest | Pasa |
| 55 | web-review | Estado de la evidencia | Los estados de un vistazo | `DocumentPage.test.tsx` | Vitest | Pasa |
| 56 | web-review | Valor sin página o sin cita | Evidencia incompleta | `DocumentPage.test.tsx` | Vitest | Pasa |
| 57 | web-review | Ir a la evidencia | Cita señalada sobre el PDF | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 58 | web-review | Ir a la evidencia | Cita repartida en varios trozos | `findQuote.test.ts` | Vitest | Pasa |
| 59 | web-review | Ir a la evidencia | Ida y vuelta en el teléfono | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 60 | web-review | Cita que no se puede señalar | Página escaneada | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 61 | web-review | Cita que no se puede señalar | Página inexistente | `detalle.spec.ts` | Playwright (e2e.sh) | Pasa |
| 62 | web-review | Incidencias | Del resumen al campo | `DocumentPage.test.tsx` | Vitest | Pasa |
| 63 | web-review | Incidencias | Hallazgo de una lista y aviso del PDF | `DocumentPage.test.tsx` | Vitest | Pasa |
| 64 | web-review | Incidencias | Hallazgos de un grupo, de una entrada y de una ruta desconocida | `DocumentPage.test.tsx` | Vitest | Pasa |
| 65 | web-review | Valor original y valor corregido | Línea que ha cambiado de puesto | `DocumentPage.test.tsx` | Vitest | Pasa |
| 66 | web-review | Borrador de correcciones | Varios cambios y deshacer | `review.test.tsx` | Vitest | Pasa |
| 67 | web-review | Borrador de correcciones | Confirmar y vaciar | `review.test.tsx` | Vitest | Pasa |
| 68 | web-review | Añadir y borrar entradas en el borrador | Corregir, borrar y añadir a la vez | `review.test.tsx` | Vitest | Pasa |
| 69 | web-review | Añadir y borrar entradas en el borrador | Editar una línea y borrarla después | `review.test.tsx` | Vitest | Pasa |
| 70 | web-review | Añadir y borrar entradas en el borrador | Demasiados cambios | `review.test.tsx` | Vitest | Pasa |
| 71 | web-review | Números escritos a mano | Números en castellano | `input.test.ts` | Vitest | Pasa |
| 72 | web-review | Números escritos a mano | Números en inglés | `input.test.ts` | Vitest | Pasa |
| 73 | web-review | Números escritos a mano | Números rechazados | `input.test.ts`, `review.test.tsx` | Vitest | Pasa |
| 74 | web-review | Números escritos a mano | Interpretación a la vista | `review.test.tsx` | Vitest | Pasa |
| 75 | web-review | Fechas y otros campos escritos a mano | Conversión de cada tipo | `review.test.tsx` | Vitest | Pasa |
| 76 | web-review | Fechas y otros campos escritos a mano | Valores que no se pueden guardar | `review.test.tsx` | Vitest | Pasa |
| 77 | web-review | Textos extraídos de varios renglones | Corregir una dirección de dos renglones | `revision.spec.ts`, `review.test.tsx` | Playwright (e2e.sh), Vitest | Pasa |
| 78 | web-review | Textos extraídos de varios renglones | Confirmar un valor con caracteres de control | `revision.spec.ts`, `review.test.tsx` | Playwright (e2e.sh), Vitest | Pasa |
| 79 | web-review | Firma con formato no reconocido | Aclarar que la firma no consta | `review.test.tsx` | Vitest | Pasa |
| 80 | web-review | Dejar un campo vacío | Borrar el texto no vacía el campo | `review.test.tsx` | Vitest | Pasa |
| 81 | web-review | Dejar un campo vacío | Campos que ya estaban vacíos | `review.test.tsx` | Vitest | Pasa |
| 82 | web-review | Guardar las correcciones | Corregir el total | `review.test.tsx` | Vitest | Pasa |
| 83 | web-review | Guardar las correcciones | Falta el nombre | `review.test.tsx` | Vitest | Pasa |
| 84 | web-review | Errores de validación de la API en su campo | Error en el segundo cambio | `review.test.tsx` | Vitest | Pasa |
| 85 | web-review | Errores de validación de la API en su campo | Petición rechazada entera | `review.test.tsx` | Vitest | Pasa |
| 86 | web-review | Conflicto con otra revisión | Otra persona ha borrado una línea anterior | `review.test.tsx` | Vitest | Pasa |
| 87 | web-review | Conflicto con otra revisión | El mismo campo y una línea que ya no existe | `review.test.tsx` | Vitest | Pasa |
| 88 | web-review | Conflicto con otra revisión | El documento ya está cerrado | `review.test.tsx` | Vitest | Pasa |
| 89 | web-review | Respuesta perdida al guardar | La corrección sí se había guardado | `review.test.tsx` | Vitest | Pasa |
| 90 | web-review | Respuesta perdida al guardar | Se guarda otra vez sin comprobar | `review.test.tsx` | Vitest | Pasa |
| 91 | web-review | Respuesta perdida al guardar | No se había guardado | `review.test.tsx` | Vitest | Pasa |
| 92 | web-review | Respuesta perdida al guardar | Seguir editando antes de comprobar | `review.test.tsx` | Vitest | Pasa |
| 93 | web-review | Respuesta perdida al guardar | Deshacer antes de comprobar algo que sí se guardó | `review.test.tsx` | Vitest | Pasa |
| 94 | web-review | Respuesta perdida al guardar | La versión siguiente es de otra persona | `review.test.tsx` | Vitest | Pasa |
| 95 | web-review | Respuesta perdida al cerrar la revisión | La aprobación sí se había guardado | `review.test.tsx` | Vitest | Pasa |
| 96 | web-review | Respuesta perdida al cerrar la revisión | El rechazo no se había guardado | `review.test.tsx` | Vitest | Pasa |
| 97 | web-review | Aviso antes de perder el borrador | Salir con cambios | `review.test.tsx` | Vitest | Pasa |
| 98 | web-review | Aviso antes de perder el borrador | Cambiar de idioma con un borrador | `review.test.tsx` | Vitest | Pasa |
| 99 | web-review | Aprobar | Aprobar con errores | `review.test.tsx` | Vitest | Pasa |
| 100 | web-review | Aprobar | Aprobar sin errores | `review.test.tsx` | Vitest | Pasa |
| 101 | web-review | Aprobar | Con cambios sin guardar | `review.test.tsx` | Vitest | Pasa |
| 102 | web-review | Cerrar solo la versión que se ha visto | Versión nueva con el diálogo abierto | `review.test.tsx` | Vitest | Pasa |
| 103 | web-review | Peticiones sin Internet y sin repeticiones | Navegador sin conexión | `queryClient.test.ts`, `review.test.tsx` | Vitest | Pasa |
| 104 | web-review | Peticiones sin Internet y sin repeticiones | Volver a la ventana | `review.test.tsx` | Vitest | Pasa |
| 105 | web-review | Rechazar | Rechazar una factura válida | `review.test.tsx` | Vitest | Pasa |
| 106 | web-review | Rechazar | Conflicto al rechazar | `review.test.tsx` | Vitest | Pasa |
| 107 | web-review | Documento sin extracción | Los tres casos | `review.test.tsx` | Vitest | Pasa |
| 108 | web-review | Documento cerrado | Factura aprobada | `review.test.tsx` | Vitest | Pasa |
| 109 | web-review | Historial de la revisión | Corrección y aprobación | `DocumentPage.test.tsx` | Vitest | Pasa |
| 110 | web-review | Datos del LLM | Dos llamadas, una sin precio | `DocumentPage.test.tsx` | Vitest | Pasa |
| 111 | web-review | Datos del LLM | Sin llamadas | `DocumentPage.test.tsx` | Vitest | Pasa |
| 112 | web-review | Nombre de quien revisa | Recordar y olvidar | `review.test.tsx` | Vitest | Pasa |
| 113 | web-review | Revisión completa contra el backend real | De la subida a la aprobación | `revision.spec.ts` | Playwright (e2e.sh) | Pasa |
| 114 | web-review | Revisión completa contra el backend real | Dos ventanas a la vez | `revision.spec.ts` | Playwright (e2e.sh) | Pasa |
| 115 | web-upload | Elegir un PDF | Elegir y procesar | `UploadPage.test.tsx` | Vitest | Pasa |
| 116 | web-upload | Elegir un PDF | Varios ficheros | `UploadPage.test.tsx` | Vitest | Pasa |
| 117 | web-upload | Un clic, una sola petición | Doble pulsación en los tres botones | `UploadPage.test.tsx` | Vitest | Pasa |
| 118 | web-upload | Comprobación previa del fichero | Ficheros no válidos | `UploadPage.test.tsx` | Vitest | Pasa |
| 119 | web-upload | Comprobación previa del fichero | Ficheros en el límite | `UploadPage.test.tsx` | Vitest | Pasa |
| 120 | web-upload | Aviso de coste | Aviso visible en los dos idiomas | `UploadPage.test.tsx` | Vitest | Pasa |
| 121 | web-upload | Lectura del flujo de eventos | Fragmentos de un byte | `eventStream.test.ts` | Vitest | Pasa |
| 122 | web-upload | Lectura del flujo de eventos | Cosas desconocidas | `eventStream.test.ts` | Vitest | Pasa |
| 123 | web-upload | Lectura del flujo de eventos | Otros finales de línea | `eventStream.test.ts` | Vitest | Pasa |
| 124 | web-upload | Pasos reales en el tique | Factura paso a paso | `UploadPage.test.tsx` | Vitest | Pasa |
| 125 | web-upload | Pasos reales en el tique | OCR y modelo desconocido | `UploadPage.test.tsx` | Vitest | Pasa |
| 126 | web-upload | Pasos reales en el tique | Eventos en directo a través del servidor web | `subida.spec.ts` | Playwright (e2e.sh) | Pasa |
| 127 | web-upload | Tiempo transcurrido | Contadores | `UploadPage.test.tsx` | Vitest | Pasa |
| 128 | web-upload | Resultado del procesado | Factura nueva | `UploadPage.test.tsx` | Vitest | Pasa |
| 129 | web-upload | Resultado del procesado | Duplicado | `UploadPage.test.tsx` | Vitest | Pasa |
| 130 | web-upload | Resultado del procesado | Documentos sin extracción | `UploadPage.test.tsx` | Vitest | Pasa |
| 131 | web-upload | Errores del procesado | Error que se puede reintentar | `UploadPage.test.tsx` | Vitest | Pasa |
| 132 | web-upload | Errores del procesado | Error que no se puede reintentar | `UploadPage.test.tsx` | Vitest | Pasa |
| 133 | web-upload | Errores del procesado | Error antes del flujo | `UploadPage.test.tsx` | Vitest | Pasa |
| 134 | web-upload | Evento final fuera del contrato | Evento final incompleto | `UploadPage.test.tsx` | Vitest | Pasa |
| 135 | web-upload | Conexión cortada | Flujo sin evento final | `UploadPage.test.tsx` | Vitest | Pasa |
| 136 | web-upload | Salir durante el procesado | Ir a la lista y volver | `UploadPage.test.tsx` | Vitest | Pasa |
| 137 | web-upload | Salir durante el procesado | Recargar a mitad | `subida.spec.ts` | Playwright (e2e.sh) | Pasa |
| 138 | web-upload | Una subida cada vez | Volver a la subida | `UploadPage.test.tsx` | Vitest | Pasa |
| 139 | web-upload | Anuncios del procesado | Región activa | `UploadPage.test.tsx` | Vitest | Pasa |
| 140 | web-upload | Páginas del PDF en la pantalla de carga | Citas reales al terminar | `subida.spec.ts` | Playwright (e2e.sh) | Pasa |
| 141 | web-upload | Páginas del PDF en la pantalla de carga | PDF dañado | `subida.spec.ts` | Playwright (e2e.sh) | Pasa |

## 3. Tareas y spec

- `tasks.md`: hay 26 de 27 tareas marcadas. Solo falta la **6.3** (Documentación), a propósito, porque la parte de `CLAUDE.md` la decide el usuario. La parte del README sí está: la web en el 3000, el aviso de coste y «Si ya tenías una demo creada…».
- `bash -ilc 'openspec validate add-web-ui --strict'`: `Change 'add-web-ui' is valid`, sale con 0.
- Backend de producción respecto a `main`: `git diff --quiet main..HEAD -- backend/src/main backend/pom.xml` sale con 0, así que no cambia nada. En `backend/` solo cambian dos tests: `LocalDeploymentFilesTest.java` y `ApiContractFilesTest.java`.

## 4. Prueba de humo

- Completa: `env -u ANTHROPIC_API_KEY scripts/smoke-compose.sh` termina con «Prueba de humo superada» y sale con 0 en **54 s**. Pasan las 21 comprobaciones `OK:`: web añadida a una demo sin web, proxy, flujo de eventos, Host ajeno, `Sec-Fetch-Site`, caché, cabeceras, ausencia de secretos y backend recreado.
- Interrumpida: `env -u ANTHROPIC_API_KEY timeout -s INT 12 scripts/smoke-compose.sh` imprime «Interrumpida» y «Limpieza: down -v del proyecto docintel-smoke», y sale con **124**.
- Después de cada una, `docker ps -a --filter label=com.docker.compose.project=docintel-smoke -q` y `docker volume ls -q --filter name=docintel-smoke_pgdata` no devuelven nada, y no queda ninguna imagen `docintel-smoke-*`. La imagen de la demo sigue igual: `proyectollm-backend:latest` = `sha256:8f33b0861f72…`.

## 5. Recorrido manual con navegador real

Se ha hecho en un entorno propio (`-p docintel-qae2e`) con `compose.yaml` y `frontend/e2e/compose.e2e.yaml`, en el puerto 28081. Antes de enviar ningún PDF se comprobó dentro del backend:

- la clave es `sk-ant-falsa-e2e`;
- `/identidad` responde `docintel-llm-falso`;
- `postgres:5432` es alcanzable, pero `1.1.1.1:443` da `Network is unreachable` y `api.anthropic.com` da `Temporary failure in name resolution`.

El recorrido usa scripts propios de Playwright: `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/tools/walk.ts`, `walk2.ts`, `extra.ts` y `upg.ts`. El completo se hizo en Chromium a 1440×900 y 390×844, y lo esencial también en Firefox.

| Paso | Chromium | Firefox |
|---|---|---|
| Subir una factura y ver la carga hasta el final | OK: clasificación con `claude-haiku-5-5`, extracción con `claude-opus-5-5` y resultado «Factura · Datos coherentes · 2.600 tokens · 0,011925 US$», en **6,6 s** de clic a resultado | OK, 5,1 s |
| El mismo PDF otra vez | OK: «Ya estaba guardado. No se ha vuelto a usar la IA.». Hay 1 documento antes y 1 después, y solo sale el paso «PDF enviado» | OK, 24 antes y 24 después |
| PDF en blanco | OK: «El PDF no tiene texto que leer», «La IA no se ha usado» | OK |
| No soportado | Fichero `.txt`: «Este fichero no es un PDF.» antes de enviar. PDF que el LLM falso no conoce: «Petición rechazada por el proveedor de LLM». La clasificación `UNSUPPORTED` no se puede provocar con el LLM falso, que solo conoce la factura y el albarán; la cubren los tests de Vitest | No ejecutado |
| Pulsar un campo y ver la cita subrayada en el PDF | OK: «pág. 1» del Total subraya «TOTAL 181,50» | OK |
| Corregir el importe `1.234,56` y la dirección de dos renglones, y guardar | OK: «Cambios guardados.». La API guarda `total=1234.56` y `"C/ Mayor 1 28001 Madrid (España)"` | OK, mismo resultado |
| Aprobar con incidencias sin motivo, y con motivo | Sin motivo no deja: «Escribe el motivo.» y el estado sigue en `PENDING`. Con motivo se aprueba: «Aprobado por Revisora QA · Motivo: Total revisado con el proveedor» | OK |
| Rechazar otro documento | OK: «Rechazado por Revisora QA · Motivo: Factura duplicada en papel» | OK |
| Lista con filtros y paginación | OK: 23 documentos, «1 de 2» y «2 de 2», y los filtros Pendientes, Aprobados y Rechazados con `?reviewStatus=…` | No ejecutado (no era parte de lo esencial) |
| Inglés y tema oscuro con un documento abierto | OK: no queda ninguna palabra en castellano en la interfaz y el contraste es correcto | OK |

En el primer intento, dos pasos de Chromium (aprobar y rechazar) fallaron por un error de **mi script**: `.last()` escogía el campo «Tu nombre» en lugar del «Motivo». Se repitieron con `getByLabel('Motivo')` y pasan (capturas 41 a 46).

Firefox escribe en la consola el aviso del propio navegador `The execution of microtasks on this page was reordered to avoid unsafe execution.`. No es un error de la aplicación. No hay errores de página ni avisos de CSP.

### Fallos visuales y de texto

No se ha encontrado ningún solape, texto cortado sin querer, texto sin traducir ni problema de contraste en claro u oscuro, en castellano o en inglés. Solo hay detalles menores, que no bloquean:

1. **Pestañas de filtro en el teléfono (390 px):** «Rechazados» queda cortada en el borde derecho. El `nav` se desplaza en horizontal (`overflow-x: auto`, scrollWidth 445 frente a 390) y tiene la barra de desplazamiento oculta, así que nada indica que hay más pestañas. Capturas: `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/extra-01-movil-lista-pestanas.png` y `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/chromium-31-movil-lista.png`.
2. **Paso de OCR en el tique:** «Reconociendo texto · página 1 de 1» se parte en dos renglones y el segundo empieza por el separador «·». Captura: `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/chromium-07-blanco.png`.
3. **Nombre del fichero elegido:** el marco de foco va pegado al texto, sin margen interior. Capturas: `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/chromium-02-subida-con-fichero.png` y `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/extra-03-subida-miniatura-2s.png`.
4. **Paginación con una sola página:** con «1 de 1» se ven igualmente «Anterior» y «Siguiente», los dos desactivados. Es coherente, pero ocupa sitio sin utilidad. Captura: `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/chromium-45-lista2-Aprobados.png`.

Hay tres cosas en las capturas que **no son fallos**:

- La miniatura en blanco de `chromium-02` y el visor vacío de `chromium-10` se deben a que la captura se hizo justo al terminar la carga. A los 2 s la miniatura ya se ve (`extra-03`).
- Los diálogos medio transparentes de `chromium-14` y `chromium-43` están capturados en mitad de la animación de entrada.
- Los subrayados a medias de `chromium-06` también están en mitad de su animación.

Todas las capturas están en `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/`.

## 6. Seguridad (nginx del entorno e2e, 127.0.0.1:28081)

- **Cabeceras:** `/`, `/documents/x`, un `/assets/` inexistente (404), `/api/documents` y `/api/nada` (404) llevan las mismas cabeceras:
  - `Content-Security-Policy: default-src 'none'; script-src 'self'; worker-src 'self'; style-src 'self'; font-src 'self'; img-src 'self' data: blob:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`;
  - `X-Content-Type-Options: nosniff`;
  - `Referrer-Policy: no-referrer`;
  - `Cross-Origin-Opener-Policy: same-origin`;
  - `Permissions-Policy: camera=(), microphone=(), geolocation=()`;
  - `Server: nginx`, sin versión.

  Las páginas llevan `Cache-Control: no-cache`, y los `/assets/*.js` llevan `public, max-age=31536000, immutable`.
- **Host ajeno:** `Host: malo.example:28081` da **403** en `/` y en `/api/documents`. Con `localhost:28081` da 200.
- **`POST` con `Sec-Fetch-Site: cross-site`:** da **403**, tanto el multipart a `/api/documents` como el JSON a `/review/approval`.
- **Almacenamiento del navegador:** al terminar, `localStorage` solo contiene `docintel.lang` y `docintel.theme` (y `docintel.reviewer` si se marca «Recordar mi nombre», como comprueba `e2e.sh`). No hay sessionStorage, IndexedDB, Cache Storage ni cookies, ni ningún dato de facturas.
- **Peticiones a terceros:** ninguna. El único origen en Chromium, Firefox y el teléfono es `http://127.0.0.1:28081`.
- **Logs:** los del backend (170 líneas) y los de nginx (215 líneas) dan 0 coincidencias con `sk-ant`, los nombres de fichero, los textos y valores de las facturas (Suministros, Talleres, Mayor 1, Madrid, 181,50, 1234.56, B12345674 y F-2026), el nombre de quien revisa («Revisora») y los dos motivos. Los WARN solo llevan códigos, como `código=OCR_NO_TEXT, página=1` y `motivo=REQUEST_REJECTED`.

## 7. Actualizar la demo sin perder datos

Se hizo en un proyecto aparte, `-p docintel-qa`, con los puertos 18180 (API) y 18181 (web) y un fichero de entorno propio con `ANTHROPIC_API_KEY=` vacía. Nunca se usó la demo.

1. Se arrancó `main` desde `git archive main`, sin servicio `web`, y se comprobó que la clave estaba vacía en el contenedor.
2. Se crearon 3 documentos sin texto (201) y se rechazó uno (200).
3. Siguiendo el README, se hizo la copia con `pg_dump`, y `tail -5` muestra «PostgreSQL database dump complete».
4. Se ejecutó `docker compose up --build -d` con la rama, en el mismo proyecto y con el mismo volumen `docintel-qa_pgdata`. Arrancan backend, postgres y web.
5. Siguen los **3 documentos**, con los mismos `id` y estados (`REJECTED`, `PENDING` y `PENDING`). En la web, la lista los muestra y el detalle enseña «Rechazado por QA main · Motivo: Página en blanco». Capturas: `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/upg-01-lista.png` y `/tmp/claude-1000/s/279095289095/scratchpad/qa.UBK3/capturas/upg-02-detalle-rechazado.png`.
6. Para terminar, `down -v --rmi local`: no queda ningún contenedor, volumen, red ni imagen de `docintel-qa`.

## Estado de la demo y del entorno

| | Al empezar | Al terminar |
|---|---|---|
| `proyectollm-backend-1` | Id `785bbbfd5224…`, StartedAt `2026-12-08T11:06:32.725329328Z`, running | Igual |
| `proyectollm-postgres-1` | Id `d61aa60ff4ea…`, StartedAt `2026-12-08T11:06:27.075625186Z`, running | Igual |
| Imagen `proyectollm-backend:latest` | `8f33b0861f72` | Igual |
| Volumen `proyectollm_pgdata` | Presente | Presente; no se ha tocado ni consultado |
| `.env` (`stat -c %Y`) | `1796727845` | `1796727845` |

- **Docker:** no queda nada de `docintel-e2e`, `docintel-qae2e`, `docintel-smoke` ni `docintel-qa`, ni contenedores, volúmenes, redes o imágenes. La lista de imágenes es la misma que al empezar.
- **Procesos:** no queda ningún proceso mío, ni Playwright, ni navegadores de prueba, ni Maven o Vite. Los procesos `/snap/firefox` que hay en marcha son el Firefox del usuario.
- **git:** el árbol sigue limpio. Solo se ha añadido este informe.
