# web-document-list Specification

## Purpose

Define la pantalla con la lista de documentos guardados: qué muestra de cada uno, el filtro por estado de revisión y la
paginación. «La web de prueba», «la web real» y los ficheros del contrato son los de `web-app`.

## Requirements

### Requirement: Datos de cada documento
La lista DEBE (MUST) mostrar de cada documento el nombre, el tipo, las páginas, el estado del procesado, el estado de revisión, la
fecha y los modelos de IA que lo procesaron, en el orden de la API. Cada estado DEBE llevar icono y texto. Un documento sin
nombre, sin tipo o sin llamadas al LLM DEBE decirlo con texto, sin dejar un hueco.

#### Scenario: Documentos distintos
- **DADO** (GIVEN) la web de prueba con una lista de dos documentos:
  - `factura.pdf`, `INVOICE`, `VALID`, `NOT_REQUIRED`, con las llamadas `claude-haiku-5-5` y `claude-opus-5-5`;
  - uno con `fileName` `null`, `documentType` `null`, `NEEDS_REVIEW`, `PENDING`, `NO_TEXT` y sin llamadas
- **CUANDO** (WHEN) se abre `/documents`
- **ENTONCES** (THEN) la primera fila contiene `"factura.pdf"`, `"Factura"`, `"Datos coherentes"`, `"Revisión opcional"`,
  `"claude-haiku-5-5"` y `"claude-opus-5-5"`
- **Y** la segunda contiene `"Sin nombre"`, `"Sin tipo"`, `"Necesita revisión"`, `"Pendiente"` y `"Sin IA"`

### Requirement: Abrir un documento
El nombre de cada documento DEBE (MUST) ser un enlace a su detalle. Al volver atrás, la lista DEBE conservar el filtro y la
página.

#### Scenario: Ida y vuelta
- **DADO** (GIVEN) la web de prueba en `/documents?reviewStatus=PENDING&page=2`
- **CUANDO** (WHEN) se abre el primer documento y se pulsa el botón Atrás del navegador
- **ENTONCES** (THEN) la ruta del detalle es `/documents/{id}`, y al volver es `/documents?reviewStatus=PENDING&page=2`

### Requirement: Filtro por estado de revisión
La lista DEBE (MUST) poder filtrarse por cada estado de revisión o mostrarse entera. El filtro DEBE estar en la URL como
`reviewStatus`, y cambiarlo DEBE volver a la primera página. Un valor desconocido en la URL DEBE tratarse como «Todos», sin
enviarlo a la API.

#### Scenario: Filtrar y compartir la URL
- **DADO** (GIVEN) la web de prueba en `/documents?page=2`
- **CUANDO** (WHEN) se elige «Pendientes»
- **ENTONCES** (THEN) la URL es `/documents?reviewStatus=PENDING` y la petición, `GET
  /api/documents?reviewStatus=PENDING&page=0&size=20`
- **Y** abrir esa URL directamente muestra «Pendientes» como filtro actual

#### Scenario: Parámetros no válidos en la URL
- **DADO** (GIVEN) la web de prueba
- **CUANDO** (WHEN) se abre `/documents?reviewStatus=pending&page=-3`
- **ENTONCES** (THEN) la petición es `GET /api/documents?page=0&size=20` y el filtro actual es «Todos»

### Requirement: Paginación
La lista DEBE (MUST) mostrar 20 documentos por página, el total y la página actual. La página DEBE estar en la URL como `page`,
de 1 a 100001, que es el máximo de la API; otro valor DEBE tratarse como 1. Una página posterior a la última DEBE decirlo y ofrecer volver a la primera.

#### Scenario: Segunda página
- **DADO** (GIVEN) la web de prueba con `totalItems` `45`
- **CUANDO** (WHEN) se abre `/documents` y se pulsa «Siguiente»
- **ENTONCES** (THEN) primero se ven `"45 documentos"` y `"1 de 3"`, con «Anterior» desactivado
- **Y** después la URL es `/documents?page=2`, la petición lleva `page=1` y se ve `"2 de 3"`

#### Scenario: Página que ya no existe
- **DADO** (GIVEN) la web de prueba con `totalItems` `1` e `items` `[]` para `page=5`
- **CUANDO** (WHEN) se abre `/documents?page=6`
- **ENTONCES** (THEN) se ve `"Esta página no tiene documentos"` y un enlace a `/documents`

#### Scenario: Página por encima del máximo de la API
- **DADO** (GIVEN) la web de prueba
- **CUANDO** (WHEN) se abren `/documents?page=100001`, `/documents?page=100002`, `/documents?page=99999999999` y `/documents?page=2.5`
- **ENTONCES** (THEN) las peticiones llevan `page=100000`, `page=0`, `page=0` y `page=0`

### Requirement: Lista vacía y carga
Sin documentos guardados, la lista DEBE (MUST) invitar a subir el primero. Si el vacío se debe al filtro, DEBE decirlo y ofrecer
quitarlo. Mientras carga, DEBE mostrar una silueta de la tabla anunciada como carga, y al cambiar de página DEBE mantener la
anterior hasta tener la nueva.

#### Scenario: Dos vacíos distintos
- **DADO** (GIVEN) la web de prueba con `items` `[]` y `totalItems` `0`
- **CUANDO** (WHEN) se abre `/documents` y `/documents?reviewStatus=REJECTED`
- **ENTONCES** (THEN) la primera muestra `"Aún no hay documentos"` con un enlace a `/`
- **Y** la segunda muestra `"Ningún documento con este estado"` con un enlace a `/documents`

#### Scenario: Cambio de página sin saltos
- **DADO** (GIVEN) la web de prueba con la página 1 cargada y la respuesta de la página 2 retenida
- **CUANDO** (WHEN) se pulsa «Siguiente» y después se libera la respuesta
- **ENTONCES** (THEN) mientras espera se siguen viendo las filas de la página 1, con `aria-busy="true"`, y después las de la 2

### Requirement: Lista contra el backend real
La lista DEBE (MUST) funcionar contra la API real a través del servidor web.

#### Scenario: Documento pendiente en la web real
- **DADO** (GIVEN) la web real con un PDF en blanco, `blanco.pdf`, subido con la API
- **CUANDO** (WHEN) se abre `/documents?reviewStatus=PENDING`
- **ENTONCES** (THEN) la fila de `blanco.pdf` contiene `"Necesita revisión"`, `"Pendiente"` y `"Sin IA"`
