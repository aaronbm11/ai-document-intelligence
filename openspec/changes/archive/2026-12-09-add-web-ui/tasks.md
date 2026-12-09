# Tareas: add-web-ui

## Reglas comunes

- **Sin LLM real.** Ningún test ni script llama a la API de Anthropic.
- **La demo del usuario no se toca.** No parar, modificar ni leer los contenedores `proyectollm-*`, su volumen, los puertos 8080
  y 3000 ni `.env`. Tampoco se usa la demo como backend de `npm run dev`: se usa `./mvnw spring-boot:test-run` en otro puerto,
  con `env -u ANTHROPIC_API_KEY` y `DOCINTEL_API`.
- **Maven**, desde `backend/`: `env -u ANTHROPIC_API_KEY ./mvnw verify`, con Docker en marcha.
- **npm**, desde `frontend/`: si no se encuentra, `bash -ilc '…'`. `npm run check` ejecuta `tsc`, `oxlint`, `vitest run` y
  `vite build`.
- **Docker** no puede montar carpetas de `/tmp`.
- **Trazabilidad.** Cada test cita `// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`; en los scripts, con
  `# Spec:`.
- **Versiones** exactas, las de la decisión 1. No se añaden más dependencias.
- **Cada bloque** se puede encargar por separado y termina con la aplicación funcionando y con `npm run check` en verde. Desde el
  bloque 2, también con `scripts/e2e.sh`; si toca el backend o el despliegue, con `./mvnw verify` y la prueba de humo.
- Los números de decisión remiten a `design.md`. «(todos)» son todos los escenarios del requisito.

## 1. Base y lista

Al terminar, `npm run dev` muestra la lista real en los dos idiomas y temas.

- [x] 1.1 `ApiContractFilesTest` en `backend/src/test/java/com/docintel/document/api`, y los ficheros de `frontend/contract/`
  (decisión 4):
  - Usa `PipelineFakes` y la API de prueba. `-Dcontract.update=true` los escribe; sin ella, solo compara.
  - Escenarios: `web-app` / «Contrato con la API» / «Ficheros al día con el backend».
- [x] 1.2 Proyecto `frontend/` con Vite, React, TypeScript estricto, Tailwind, oxlint y Vitest, y `npm run check`:
  - Proxy de `/api` en desarrollo. Fuentes, tokens de color y medidas de la decisión 11, en claro y oscuro.
  - `pdfjs-dist` y la copia de sus recursos a `public/pdfjs/` antes de `dev` y de `build` (decisión 8).
  - Componentes de shadcn/ui con el estilo `base-nova` (decisiones 1 y 2), ajustados a los tokens.
  - `.gitignore`: `test-results/`, `playwright-report/`, `frontend/e2e/capturas/` y `frontend/public/pdfjs/`.
  - Escenarios: `web-app` / «Servidor de desarrollo» (todos).
- [x] 1.3 `src/api`: esquemas zod, tipos, catálogo de campos y cliente HTTP con `Accept-Language` y errores, y la configuración de
  React Query (decisión 7). `fetch` simulado para los tests.
  - Escenarios: `web-app` / «Contrato con la API» / «Esquemas que aceptan las respuestas reales» (los JSON, y los datos de los
    flujos leídos por líneas) y «Catálogo igual en los dos lados».
- [x] 1.4 `src/i18n` y `src/lib`: tablas de textos, `t`, plurales, números, fechas y mensajes de los hallazgos (decisión 6).
  - Escenarios: `web-app` / «Tablas de textos de la interfaz», «Formato de números e importes» y «Formato de fechas» (todos).
- [x] 1.5 Cabecera, rutas, tema, idioma y `boot.js`. Hasta el bloque 4, `/` redirige a `/documents` y «Subir» no aparece.
- [x] 1.6 Lista de documentos (decisión 13), con tabla y fichas. Hasta el bloque 3, el nombre no es un enlace.
  - Escenarios:
    - `web-document-list` / «Datos de cada documento», «Filtro por estado de revisión», «Paginación» y «Lista vacía y carga»
      (todos);
    - `web-app` / «Errores de la API» / «Servidor parado»;
    - `web-app` / «Idioma de la interfaz» / «Idioma inicial»;
    - `web-app` / «Rutas de la web» (todos).

## 2. Despliegue y pruebas con navegador

Al terminar, `docker compose up --build` sirve la web en `http://127.0.0.1:3000`.

- [x] 2.1 `frontend/Dockerfile`, `.dockerignore`, `nginx.conf` con las cabeceras y el rechazo de peticiones ajenas (decisión 9), y el servicio `web` en `compose.yaml`.
  Tests nuevos en `LocalDeploymentFilesTest`.
  - Escenarios: `local-deployment` / «Imagen de la web», «Servicio web en la demo» (todos) y «Proxy de la API en el mismo origen» /
    «Configuración del proxy».
- [x] 2.2 Prueba de humo con la web. `compose.smoke.yaml` publica los dos puertos, y el test existente «Ficheros de la prueba de
  humo» se adapta:
  - Arranca primero `postgres` y `backend`, y añade `web` después de rechazar `blanco.pdf`.
  - Comprueba que los puertos 18080 y 18081 están libres.
  - `factura.pdf` solo se envía a un contenedor en el que ya se ha comprobado que la clave está vacía. Si se recrea, se vuelve a
    comprobar.
  - Escenarios de `local-deployment`:
    - «Puerto propio de la prueba de humo», «Peticiones de otras webs», «Rutas y caché de la web», «Cabeceras de seguridad de la web», «Web sin secretos» y
      «Actualizar una demo sin web» (todos);
    - «Proxy de la API en el mismo origen» / «Errores del backend a través de la web», «Flujo de eventos a través de la web» y
      «Backend recreado con la web en marcha».
- [x] 2.3 Entorno de extremo a extremo (decisión 10): `scripts/e2e.sh`, `frontend/e2e/compose.e2e.yaml`, el LLM falso, la creación de
  los PDF con Chromium y la configuración de Playwright.
  - El LLM falso rechaza con 401 cualquier clave que no sea la suya y con 400 un documento que no conoce.
  - `web` está en las dos redes y lo demás solo en la interna. Playwright abre `http://127.0.0.1:28081`, un host que nginx admite.
  - El LLM falso responde `docintel-llm-falso` en `/identidad`.
  - Primeros tests: la lista y el tema.
  - Escenarios: `local-deployment` / «Entorno de extremo a extremo sin LLM real» (todos); `web-document-list` / «Lista contra el
    backend real» (todos); `web-app` / «Tema claro y oscuro» (todos).

## 3. Detalle y visor, solo lectura

Al terminar, cada documento se abre con su PDF, su evidencia, sus incidencias, su historial y sus datos del LLM.

- [x] 3.1 `src/pdf`: dibujo de una página, capa de texto y búsqueda de la cita (decisión 8).
  - Escenarios: `web-review` / «Ir a la evidencia» / «Cita repartida en varios trozos».
- [x] 3.2 Detalle en dos columnas o en pestañas, campos por grupos, estados de la evidencia e incidencias (decisiones 11 y 13). El
  nombre de la lista pasa a ser un enlace.
  - Escenarios:
    - `web-review` / «Todos los campos del documento», «Estado de la evidencia», «Valor sin página o sin cita» e «Incidencias»
      (todos);
    - `web-document-list` / «Abrir un documento» (todos);
    - `web-app` / «Errores de la API» / «Problem Details», «Respuesta fuera del contrato» y «Claves que aún no conoce»;
    - `web-app` / «Idioma de la interfaz» / «Cambiar de idioma en un documento».
- [x] 3.3 Reproducción del historial, valor original frente a corregido, historial y datos del LLM (decisión 7).
  - Escenarios: `web-review` / «Valor original y valor corregido», «Historial de la revisión» y «Datos del LLM» (todos).
- [x] 3.4 Visor en la web real.
  - Escenarios:
    - `web-review` / «PDF junto a los datos» y «Cita que no se puede señalar» (todos);
    - `web-review` / «Ir a la evidencia» / «Cita señalada sobre el PDF» e «Ida y vuelta en el teléfono»;
    - `web-app` / «Contenido que no es de confianza» (todos).

## 4. Subida y procesado en directo

Al terminar, se puede subir un PDF desde el navegador y ver el procesado.

- [x] 4.1 Lector SSE (decisión 5), sin React. El test de 1.3 que leía los flujos por líneas pasa a usarlo.
  - Escenarios: `web-upload` / «Lectura del flujo de eventos» (todos).
- [x] 4.2 Pantalla de subida en `/`, con «Subir» en la cabecera, y la subida en un contexto por encima de las rutas.
  - El `fetch` sale del clic, con una guarda síncrona (decisión 5).
  - Escenarios: `web-upload` / «Elegir un PDF», «Comprobación previa del fichero» y «Aviso de coste» (todos).
- [x] 4.3 Tique con los pasos, los tiempos, el resultado y los errores, y el indicador de la cabecera.
  - Escenarios de `web-upload`:
    - «Pasos reales en el tique» / «Factura paso a paso» y «OCR y modelo desconocido»;
    - «Un clic, una sola petición», «Tiempo transcurrido», «Resultado del procesado», «Errores del procesado», «Evento final fuera
      del contrato», «Conexión cortada», «Una subida cada vez» y
      «Anuncios del procesado» (todos);
    - «Salir durante el procesado» / «Ir a la lista y volver».
- [x] 4.4 La hoja y la secuencia animada de la decisión 12, con su versión de movimiento reducido. Tests en la web real.
  - Escenarios:
    - `web-upload` / «Pasos reales en el tique» / «Eventos en directo a través del servidor web»;
    - `web-upload` / «Salir durante el procesado» / «Recargar a mitad»;
    - `web-upload` / «Páginas del PDF en la pantalla de carga» (todos);
    - `web-app` / «Accesibilidad» / «Movimiento reducido».

## 5. Revisión

Al terminar, está completo el flujo: corregir, aprobar y rechazar.

- [x] 5.1 Conversión de lo que escribe la persona (decisión 6), sin React.
  - Escenarios: `web-review` / «Números escritos a mano» / «Números en castellano», «Números en inglés» y «Números rechazados».
- [x] 5.2 Borrador, edición de campos, entradas y guardado, con el nombre de quien revisa (decisión 7). El cálculo de las operaciones
  va en una función pura.
  - Escenarios de `web-review`:
    - «Números escritos a mano» / «Interpretación a la vista»;
    - «Borrador de correcciones», «Añadir y borrar entradas en el borrador», «Fechas y otros campos escritos a mano», «Dejar un
      campo vacío», «Guardar las correcciones», «Errores de validación de la API en su campo», «Aviso antes de perder el borrador» y «Nombre de quien revisa»
      (todos).
- [x] 5.3 Aprobar, rechazar, documentos sin extracción y documentos cerrados.
  - Escenarios de `web-review`:
    - «Aprobar», «Peticiones sin Internet y sin repeticiones», «Documento sin extracción» y «Documento cerrado» (todos);
    - «Rechazar» / «Rechazar una factura válida».
- [x] 5.4 Conflictos y respuestas perdidas (decisión 7). Primero se reconoce la acción propia y después se recoloca lo que quede. Las dos
  son funciones puras que usan la reproducción del historial de 3.3.
  - Escenarios de `web-review`:
    - «Conflicto con otra revisión», «Respuesta perdida al guardar», «Respuesta perdida al cerrar la revisión» y «Cerrar solo la versión
      que se ha visto» (todos);
    - «Rechazar» / «Conflicto al rechazar».
- [x] 5.5 Recorridos en la web real. El completo, también en Firefox.
  - Escenarios: `web-review` / «Revisión completa contra el backend real» (todos); `web-app` / «Sin terceros ni datos guardados en el
    navegador» (todos).
- [x] 5.6 Correcciones de la revisión de código:
  - Conversión de los textos extraídos y firma sin opción marcada (decisión 6). La conversión es una función pura que usan el control y
    «Confirmar valor».
  - Escenarios de `web-review`: «Textos extraídos de varios renglones» y «Firma con formato no reconocido» (todos).
  - Tests que faltan de la decisión 7:
    - `reviewState.ts`: una corrección idéntica de otra persona no se toma como propia; una decisión con otro motivo, tampoco; y «Tu
      corrección anterior sí se guardó» no sale si la entrada se iba a borrar.
    - `useReview.ts`, donde se pueda observar: la cancelación de las cargas en curso, la guarda de envío en curso y `forget()` tras un 422 y
      un 409.
    - `queryClient.ts`: `networkMode: 'always'` en consultas y acciones.
  - `scripts/smoke-compose.sh` borra al terminar las imágenes `docintel-smoke-*` que construye, y solo esas (`--rmi local` en la limpieza
    final, como `scripts/e2e.sh`). Ni su código de salida ni los escenarios de limpieza cambian.
  - Al acabar, repetir la verificación de 6.4.

- [x] 5.7 Paleta cálida (decisión 11, «Color», y decisión 12, «Colores de la secuencia»; petición del usuario tras probar la web):
  - Tokens de los dos temas en `frontend/src/styles/index.css` con los valores de la tabla, incluido el nuevo `marker-edge` (solo en
    claro) y `--marker-foreground` `#2B1D16`.
  - Colores escritos a mano que siguen con la paleta verde: `--primary` y `--muted` de `src/features/upload/processing.css` (la línea
    de luz y el sello usan la acción clara en los dos temas, porque la hoja es siempre blanca); la selección de texto del visor en
    `index.css` (`rgb(11 90 87 / 0.3)`, pasa a la acción clara al 30 %); y el fondo del diálogo en `src/components/ui/alert-dialog.tsx`
    (`#0c1413` al 60 %, pasa a `#16100C` al 60 %). Los blancos de la hoja (`#fff`) se quedan.
  - Botón «Rechazar» y su confirmación: contorno y texto en mal, sin relleno, con `Ban`. El único botón relleno es el de acción.
  - `frontend/public/favicon.svg`: `#0B5A57` pasa a `#9A3A16`. No hay `<meta name="theme-color">` y no se añade.
  - Un test unitario que lee los valores de `index.css`, calcula el contraste de cada par de la tabla de la decisión 11 y falla si
    alguno baja de su mínimo. Lee cada token del fichero (también `--marker-foreground` y `--marker-edge`), sin valores copiados en
    el propio test.
  - `frontend/e2e/tema.spec.ts` pasa de `rgb(237, 241, 240)` y `rgb(12, 20, 19)` a `rgb(245, 237, 227)` y `rgb(22, 16, 12)`.
  - Escenarios: `web-app` / «Tema claro y oscuro» / «Tema recordado» (valores nuevos) y «Accesibilidad» / «Sin infracciones
    automáticas», en claro y en oscuro.
  - Regenerar las capturas de 6.2 y revisarlas con la decisión 11 delante. Al acabar, repetir la verificación de 6.4.

## 6. Acabado y cierre

- [x] 6.1 Accesibilidad y pantallas estrechas. Corregir lo que descubran estos tests.
  - Escenarios: `web-app` / «Accesibilidad» / «Sin infracciones automáticas» y «Recorrido con el teclado», y «Pantallas estrechas»
    (todos).
- [x] 6.2 Capturas en `frontend/e2e/capturas/`, fuera de git, con `scripts/e2e.sh --grep @capturas`:
  - Pantallas: subida vacía y con fichero, procesado en la clasificación y en la extracción, resultado, error, lista, detalle con una
    evidencia señalada, detalle con borrador y diálogo de aprobación.
  - Cada una a 1440 × 900 en es claro, es oscuro y en claro, y a 390 × 844 en es claro.
  - Revisarlas con la decisión 11 delante y corregir solapes, cortes de texto y desalineaciones. La sesión principal las mirará
    después.
- [x] 6.3 Documentación:
  - `README.md`: la web en `http://127.0.0.1:3000` como forma principal de usar la demo, con el aviso de coste; qué hacer con una demo
    ya creada (`docker compose up --build -d` conserva los datos y `down -v` los borra); desarrollo con `npm run dev` y
    `DOCINTEL_API`; `npm run check`, `scripts/e2e.sh` y la descarga de navegadores; y cómo regenerar el contrato.
  - `CLAUDE.md`, en las convenciones: estructura de `frontend/`, importes como cadena y nunca como `number`, textos siempre en las dos
    tablas, `fetch` simulado o LLM falso en los tests, y regenerar `frontend/contract/` al cambiar la API. **Aplazado:** el texto
    está redactado, pero `CLAUDE.md` solo cambia con el visto bueno explícito del usuario, que queda pendiente para otro momento.
  - Comentarios de cabecera de `compose.yaml` y de los dos scripts.
- [x] 6.4 Verificación final: `env -u ANTHROPIC_API_KEY ./mvnw verify`, `npm ci`, `npm run check`, `npm audit`,
  `scripts/smoke-compose.sh`, `scripts/e2e.sh` y `openspec validate add-web-ui --strict`.

## Al archivar

No es una tarea de implementación. `openspec archive` no cambia el `Purpose` de una capacidad que ya existe, así que la sesión
principal sustituye a mano el principio del de `local-deployment`, hasta «La prueba de humo», por:

> Define la demo local con Docker Compose: PostgreSQL con sus datos en un volumen, el backend en una imagen propia con Tesseract y la
> web en una imagen con nginx, que hace de proxy de la API. Todo se publica solo en la interfaz de bucle local, con los secretos fuera
> de las imágenes y del repositorio. Define también el entorno de extremo a extremo, que usa esas imágenes con un LLM falso. En sus
> escenarios:
>
> - **«Los ficheros de despliegue»** son `compose.yaml` (raíz), `backend/Dockerfile`, `backend/.dockerignore`, `.env.example` y
>   `.gitignore`, leídos por un test JUnit estático que corre en `./mvnw verify`. `compose.yaml` se interpreta como YAML.

En el punto de «La prueba de humo», «solo cambia el puerto publicado a `127.0.0.1:18080`» pasa a ser «solo cambia los puertos
publicados a `127.0.0.1:18080` (backend) y `127.0.0.1:18081` (web)».
