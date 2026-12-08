-- Esquema inicial de la persistencia de documentos (add-persistence-docker, decisión 1 del diseño).
-- document: metadatos en columnas y el resultado completo en jsonb (formato propio, result_format_version = 1).
-- document_content: el PDF original, aparte para no leerlo al consultar.
-- llm_call: una fila por llamada al LLM, para agregar tokens y coste con SQL.

CREATE TABLE document (
    id                    uuid         NOT NULL,
    sha256                char(64)     NOT NULL,
    file_name             text         NULL,
    size_bytes            bigint       NOT NULL,
    page_count            int          NOT NULL,
    status                varchar(20)  NOT NULL,
    outcome               varchar(20)  NOT NULL,
    document_type         varchar(20)  NULL,
    created_at            timestamptz  NOT NULL,
    result_format_version smallint     NOT NULL,
    result                jsonb        NOT NULL,
    CONSTRAINT pk_document PRIMARY KEY (id),
    CONSTRAINT uk_document_sha256 UNIQUE (sha256),
    CONSTRAINT ck_document_sha256 CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_document_status CHECK (status IN ('VALID', 'NEEDS_REVIEW', 'UNSUPPORTED')),
    CONSTRAINT ck_document_outcome CHECK (outcome IN ('EXTRACTED', 'UNSUPPORTED', 'AMBIGUOUS', 'NO_TEXT')),
    CONSTRAINT ck_document_type CHECK (document_type IN ('INVOICE', 'DELIVERY_NOTE', 'UNSUPPORTED'))
);

CREATE TABLE document_content (
    document_id uuid  NOT NULL,
    content     bytea NOT NULL,
    CONSTRAINT pk_document_content PRIMARY KEY (document_id),
    CONSTRAINT fk_document_content_document FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE CASCADE
);

CREATE TABLE llm_call (
    id                 bigint GENERATED ALWAYS AS IDENTITY,
    document_id        uuid        NOT NULL,
    position           smallint    NOT NULL,
    stage              varchar(20) NOT NULL,
    provider           text        NOT NULL,
    model              text        NOT NULL,
    prompt_version     text        NOT NULL,
    input_tokens       bigint      NOT NULL,
    output_tokens      bigint      NOT NULL,
    latency_millis     bigint      NOT NULL,
    estimated_cost_usd numeric     NULL,
    CONSTRAINT pk_llm_call PRIMARY KEY (id),
    CONSTRAINT fk_llm_call_document FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE CASCADE,
    CONSTRAINT uk_llm_call_document_position UNIQUE (document_id, position),
    CONSTRAINT ck_llm_call_stage CHECK (stage IN ('CLASSIFICATION', 'EXTRACTION'))
);
