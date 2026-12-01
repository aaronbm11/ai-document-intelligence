## MODIFIED Requirements

### Requirement: Tests del adaptador sin LLM real
Los tests de los adaptadores de Claude NO DEBEN (MUST NOT) llamar a la API real: usan un servidor HTTP falso local.
Las pruebas reales (`ClaudeLiveSmokeTest` y `ClaudeClassifierLiveSmokeTest`) llevan la etiqueta `llm`, se excluyen del
build por defecto y del perfil `ocr`, solo se ejecutan con el perfil Maven `llm` y se abortan si falta
`ANTHROPIC_API_KEY`.

#### Scenario: Build por defecto sin la prueba real
- **DADO** (GIVEN) las dependencias de Maven ya descargadas y la variable `ANTHROPIC_API_KEY` sin definir
- **CUANDO** (WHEN) se ejecuta `./mvnw -o verify` desde `backend/`
- **ENTONCES** (THEN) el build termina en verde
- **Y** en `target/surefire-reports` no aparecen `ClaudeLiveSmokeTest` ni `ClaudeClassifierLiveSmokeTest`

#### Scenario: Perfil de OCR sin la prueba real
- **DADO** (GIVEN) Tesseract instalado con el idioma `spa`
- **CUANDO** (WHEN) se ejecuta `./mvnw -Pocr verify` desde `backend/`
- **ENTONCES** (THEN) en `target/surefire-reports` no aparecen `ClaudeLiveSmokeTest` ni `ClaudeClassifierLiveSmokeTest`

#### Scenario: Perfil llm sin clave
- **DADO** (GIVEN) la variable `ANTHROPIC_API_KEY` sin definir
- **CUANDO** (WHEN) se ejecuta `./mvnw -Pllm -Dgroups=llm test` desde `backend/`
- **ENTONCES** (THEN) `ClaudeLiveSmokeTest` y `ClaudeClassifierLiveSmokeTest` aparecen como abortados (saltados) con un mensaje que contiene `"ANTHROPIC_API_KEY"`
- **Y** el build termina en verde

#### Scenario: Prueba real con confirmación del usuario
- **DADO** (GIVEN) la confirmación explícita del usuario y una `ANTHROPIC_API_KEY` válida
- **CUANDO** (WHEN) se ejecuta `./mvnw -Pllm -Dgroups=llm test` desde `backend/`
- **ENTONCES** (THEN) `ClaudeLiveSmokeTest` extrae el tipo `INVOICE` de las páginas de la factura con la configuración por defecto y obtiene `number.value` `"F-2026/001"` y `total.value` `181.50`
- **Y** sus metadatos tienen un modelo que empieza por `"claude-opus-5-5"`, tokens de entrada y de salida mayores que 0 y coste mayor que 0
