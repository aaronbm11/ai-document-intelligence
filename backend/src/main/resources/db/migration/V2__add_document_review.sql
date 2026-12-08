-- Revisión humana de los documentos (add-human-review, decisión 7 del diseño).
-- document: estado y versión de la revisión, en columnas para filtrar y paginar sin JOIN y sin leer el jsonb. Los
-- documentos ya guardados quedan en la versión 0, pendientes si su procesado concluyó NEEDS_REVIEW. review_status no tiene
-- valor por defecto: uno fijo sería falso para parte de los documentos.
-- review_action: una fila por acción, con la versión que deja. changes solo en las correcciones. Los datos originales
-- (document.result) no se tocan.

ALTER TABLE document ADD COLUMN review_status varchar(20) NULL;
ALTER TABLE document ADD COLUMN review_version int NOT NULL DEFAULT 0;
UPDATE document SET review_status = CASE WHEN status = 'NEEDS_REVIEW' THEN 'PENDING' ELSE 'NOT_REQUIRED' END;
ALTER TABLE document ALTER COLUMN review_status SET NOT NULL;
ALTER TABLE document ADD CONSTRAINT ck_document_review_status
    CHECK (review_status IN ('NOT_REQUIRED', 'PENDING', 'APPROVED', 'REJECTED'));

CREATE TABLE review_action (
    document_id uuid        NOT NULL,
    version     int         NOT NULL,
    type        varchar(20) NOT NULL,
    reviewer    text        NOT NULL,
    reason      text        NULL,
    created_at  timestamptz NOT NULL,
    changes     jsonb       NULL,
    CONSTRAINT pk_review_action PRIMARY KEY (document_id, version),
    CONSTRAINT fk_review_action_document FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE CASCADE,
    CONSTRAINT ck_review_action_type CHECK (type IN ('CORRECTION', 'APPROVAL', 'REJECTION')),
    CONSTRAINT ck_review_action_changes CHECK ((type = 'CORRECTION') = (changes IS NOT NULL))
);
