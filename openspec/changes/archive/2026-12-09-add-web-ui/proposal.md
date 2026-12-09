# Propuesta: add-web-ui

## Why

Todo el flujo (subir, procesar, revisar) existe en la API, pero solo se puede usar con `curl`. Para probarlo a mano y
enseñarlo como portfolio hace falta una interfaz web. El valor del proyecto, que cada dato lleva su evidencia y una persona
puede comprobarlo, solo se ve con el PDF al lado de los datos.

## What Changes

- **Aplicación web nueva** en `frontend/`, con React y TypeScript, en castellano e inglés, con modo claro y oscuro:
  - **Subida:** arrastrar o elegir un PDF. Avisa del coste y no envía nada hasta que la persona lo confirma.
  - **Procesado en directo:** el PDF real a un lado y un tique que imprime una línea con cada paso que avisa el backend. Sin
    porcentajes ni pasos inventados.
  - **Lista:** estados, tipo, fecha y modelos de IA de cada documento, con filtro y paginación en la URL.
  - **Detalle y revisión:** el PDF junto a los datos. Al elegir un campo, el visor va a su página y subraya la cita. Permite
    corregir, añadir y borrar líneas, aprobar y rechazar, y muestra el historial y los datos del LLM.
- **Servicio `web` en Docker Compose**, en `http://127.0.0.1:3000`: sirve la web y hace de proxy de `/api` en el mismo
  origen. La API sigue en el puerto 8080.
- **Contrato vigilado por tests:** el backend genera respuestas JSON reales y el frontend comprueba sus tipos con ellas.
- **Pruebas de extremo a extremo** con navegador, backend, OCR y PostgreSQL reales, y un servidor falso en lugar del LLM, en
  una red sin salida a Internet.

El código de producción del backend no cambia.

## Capacidades afectadas

- **Nuevas:**
  - `web-app`: contrato, errores, idiomas, formatos, rutas, tema, accesibilidad y seguridad comunes a todas las pantallas.
  - `web-upload`: subida y procesado en directo.
  - `web-document-list`: lista de documentos.
  - `web-review`: detalle, visor del PDF, correcciones, aprobación y rechazo.
- **Modificada:** `local-deployment`, con la imagen y el servicio web, el proxy, las cabeceras de seguridad, la prueba de humo
  y el entorno de extremo a extremo.

## Fuera de este cambio

- Inicio de sesión y usuarios. El nombre de quien revisa se escribe a mano y nadie lo comprueba.
- Edición de prompts.
- Panel de evaluación y comparación de modelos.
- Borrado de documentos.
- Subida de varios ficheros a la vez.
- Cancelar un procesado o recuperar su progreso después de recargar la página.
- Aplicación móvil. La web sí se puede usar en pantallas estrechas.
- Despliegue en la nube.
- Búsqueda y otros filtros en la lista: la API solo filtra por estado de revisión.

## Impacto

- **Código:** carpeta `frontend/` nueva. En el backend, solo tests.
- **Despliegue:** `compose.yaml` gana un servicio. Los datos, el volumen, `.env` y el puerto 8080 no cambian.
- **Herramientas de desarrollo:** Node 26 y npm 11. Las pruebas de extremo a extremo descargan Chromium y Firefox de
  Playwright (1 GB) en la carpeta del usuario, sin permisos de administrador.
- **Coste:** ninguno al desarrollar y probar. Con la clave en `.env`, cada documento nuevo que se suba desde la web cuesta lo
  mismo que con `curl`.
