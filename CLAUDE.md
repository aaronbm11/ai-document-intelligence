# AI Document Intelligence

Aplicación de portfolio que recibe PDF de **facturas y albaranes**, extrae sus datos con un LLM y los convierte en
datos estructurados, validados y revisables por una persona.

- **Backend:** Java 21 + Spring Boot (monolito modular). PDFBox para texto, Tesseract para OCR, PostgreSQL.
- **Frontend:** React + TypeScript.
- **LLM:** detrás de una interfaz propia (`DocumentExtractor`); primer proveedor Anthropic (Claude).
- **Entorno:** demo local con Docker Compose.

## Alcance

Dentro: clasificación `INVOICE` / `DELIVERY_NOTE` / `UNSUPPORTED`, extracción por campos con evidencia
(página + cita), validación determinista en Java, revisión humana, persistencia, evaluación con dataset etiquetado
y comparación de modelos.

Fuera: cualquier otro tipo de documento, despliegue cloud/Kubernetes, microservicios, autenticación empresarial,
CI/CD avanzado y fine-tuning.

Si una petición se sale del alcance, avisa antes de hacer nada.

## Flujo de trabajo: OpenSpec

**No se escribe código de producción sin un cambio de OpenSpec aprobado.**

- `openspec/specs/`: cómo funciona el sistema hoy. Solo cambia al archivar.
- `openspec/changes/<change-id>/`: los cambios propuestos (`proposal.md`, `design.md`, `tasks.md` y los deltas en
  `specs/<capability>/spec.md`).
- `openspec/config.yaml`: contexto y reglas por artefacto que OpenSpec inyecta al generar propuestas, specs y tareas.

Versión instalada: OpenSpec 2.x (`openspec --help`). Node está instalado con nvm y solo se carga en shells interactivas:
si `openspec` no se encuentra, ejecútalo como `bash -ilc 'openspec <comando>'`.

### Ciclo de un cambio y quién hace cada paso

| # | Paso | Responsable | Salida |
|---|------|-------------|--------|
| 1 | Proponer | `spec-author` | `openspec/changes/<id>/` completo; `openspec validate <id> --strict` pasa |
| 2 | Revisar la spec | `spec-reviewer` | Veredicto `APROBADO` o lista de bloqueos; si hay bloqueos, se vuelve al paso 1 |
| 3 | **Aprobación humana de la spec** | usuario | Visto bueno explícito |
| 4 | Implementar | `implementer` | Código + tests, tareas marcadas en `tasks.md` |
| 5 | Revisar el código | `code-reviewer` | Veredicto `APROBADO` o hallazgos; si hay hallazgos, se vuelve al paso 4 |
| 6 | Verificar | `qa-evaluator` | Informe: build, tests, cobertura de escenarios y, si aplica, métricas de evaluación |
| 7 | **Aprobación humana del resultado** | usuario | Visto bueno explícito |
| 8 | Archivar | sesión principal | Se ejecuta `openspec archive <id>`, se hace commit |

La sesión principal hace de orquestadora: delega cada paso en el agente que le toca, le pasa el `change-id` y no
se salta pasos. Si dos rondas de revisión siguen bloqueadas, se para y pregunta al usuario.

### Reglas de integridad

1. **Separación de funciones:** un agente nunca revisa su propio trabajo. Los revisores son de solo lectura.
2. **Trazabilidad:** cada `#### Scenario` de la spec tiene al menos un test, y el nombre del test o un comentario
   cita el requisito (`// Spec: invoice-extraction / Requirement: Totales coherentes`).
3. **Nada fuera de la spec:** el código que no responde a una tarea de `tasks.md` se elimina o se propone como un
   cambio nuevo.
4. **Definición de terminado:** el build compila, todos los tests pasan, todas las tareas están marcadas, los dos
   revisores han aprobado y el usuario ha dado su visto bueno.
5. **Un cambio cada vez:** un cambio, una rama (`change/<id>`). Se archiva antes de empezar el siguiente cambio
   relacionado.

## Convenciones de código

- **Paquetes del backend por módulo:** `document` (carga y gestión), `processing` (PDF/OCR), `extraction` (LLM),
  `validation`, `review`, `evaluation`. Un módulo no accede a las clases internas de otro.
- La lógica de negocio no depende de ningún SDK de LLM. Solo los adaptadores dentro de `extraction` lo importan.
- DTOs inmutables (`record`), Bean Validation en la entrada y reglas de negocio en servicios testeables sin Spring.
- **Tests:** JUnit 5 + AssertJ; Testcontainers para PostgreSQL. **Los tests nunca llaman a un LLM real:** usan un
  extractor falso o respuestas grabadas. Las llamadas reales solo se hacen en la evaluación, y siempre con
  confirmación del usuario porque cuestan dinero.
- **Secretos:** las claves van en variables de entorno o en `.env`, que está en `.gitignore`. Nunca se suben al repositorio.
- **Frontend (`frontend/`):** `src/api` (cliente, esquemas y contrato), `src/app` (rutas, cabecera y preferencias),
  `src/features` (`upload`, `documents` y `review`), `src/pdf`, `src/i18n`, `src/components`, `src/lib` y `e2e` (Playwright).
  - Los importes son cadenas de principio a fin, nunca `number`.
  - Los textos van siempre en las dos tablas, `src/i18n/es.ts` y `src/i18n/en.ts`.
  - Los tests usan `fetch` simulado o el LLM falso de `e2e/`, nunca la API real de Anthropic.
  - Al cambiar la API, se regenera `frontend/contract/` (la orden está en el README).

## Reglas específicas del LLM

- Salida estructurada con un esquema JSON por tipo de documento. Además, se valida siempre en Java.
- **Cada campo extraído es `{ value, page, quote }`.** Java comprueba que `quote` aparece en el texto de esa página.
  Si no aparece, el campo se marca como *sin respaldo* y va a revisión.
- Un campo ausente es `null`. El modelo no debe inferir ni completar datos, y las instrucciones lo dicen explícitamente.
- En cada extracción se registran el proveedor, el modelo exacto, la versión del prompt, los tokens, la latencia y el coste estimado.
- Los prompts están versionados en ficheros (por ejemplo `prompts/invoice/v1.md`), no escritos dentro del código.
