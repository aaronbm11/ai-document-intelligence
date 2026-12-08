package com.docintel.document;

import com.docintel.review.ReviewStatus;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Servicio de aplicación de los documentos, sin dependencias de Spring: calcula el SHA-256 del fichero, devuelve el
 * documento ya guardado si lo hay (sin llamar al pipeline) y, si no, lleva el fichero por el {@link DocumentPipeline}
 * y guarda el resultado completado a través del puerto {@link DocumentRepository}.
 *
 * <ul>
 *   <li>Los rechazos y los fallos del LLM se devuelven tal cual y no se guardan: repetir la subida vuelve a procesar el
 *       fichero.
 *   <li>Si otra subida guarda el mismo hash entretanto ({@link DuplicateDocumentException}), se devuelve el documento
 *       que quedó guardado; las llamadas al LLM de esta subida no se guardan.
 *   <li>No abre transacciones: la única es la de {@link DocumentRepository#save(NewDocument)}, después del pipeline.
 * </ul>
 *
 * <p>Registra una línea por documento con su id; nunca el nombre del fichero, el texto, las citas ni los valores.
 */
public final class DocumentService {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentService.class);

    private final DocumentPipeline pipeline;
    private final DocumentRepository repository;
    private final Clock clock;
    private final Supplier<UUID> idSupplier;

    public DocumentService(DocumentPipeline pipeline, DocumentRepository repository, Clock clock,
            Supplier<UUID> idSupplier) {
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.idSupplier = Objects.requireNonNull(idSupplier, "idSupplier");
    }

    /**
     * Sube un fichero.
     *
     * @param content contenido del fichero, no nulo
     * @param fileName nombre original (informativo, puede ser nulo); no va al log
     */
    public SubmissionResult submit(byte[] content, String fileName) {
        return submit(content, fileName, step -> {});
    }

    /**
     * Como {@link #submit(byte[], String)}, con un aviso justo antes de empezar cada paso del procesado. Un duplicado no
     * tiene ninguno.
     *
     * @param listener quien recibe los avisos, no nulo
     */
    public SubmissionResult submit(byte[] content, String fileName, ProgressListener listener) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(listener, "listener");
        String sha256 = sha256(content);
        Optional<StoredDocument> existing = repository.findBySha256(sha256);
        if (existing.isPresent()) {
            return duplicate(existing.get());
        }
        PipelineResult result = pipeline.process(content, fileName, listener);
        return switch (result) {
            case PipelineResult.Rejected rejected -> new SubmissionResult.Rejected(rejected);
            case PipelineResult.Failed failed -> new SubmissionResult.Failed(failed);
            case PipelineResult.Completed completed -> save(sha256, content, completed);
        };
    }

    /** Documento guardado con ese id, o vacío si no existe. */
    public Optional<StoredDocument> find(UUID id) {
        return repository.findById(Objects.requireNonNull(id, "id"));
    }

    /** Página de la lista de documentos, los más recientes primero, con un filtro opcional por estado de revisión. */
    public DocumentPage list(Optional<ReviewStatus> reviewStatus, int page, int size) {
        return repository.list(Objects.requireNonNull(reviewStatus, "reviewStatus"), page, size);
    }

    /** PDF original del documento con ese id, o vacío si no existe. */
    public Optional<DocumentContent> findContent(UUID id) {
        return repository.findContent(Objects.requireNonNull(id, "id"));
    }

    private SubmissionResult save(String sha256, byte[] content, PipelineResult.Completed completed) {
        NewDocument document = new NewDocument(idSupplier.get(), sha256,
                clock.instant().truncatedTo(ChronoUnit.MICROS), content, completed);
        try {
            repository.save(document);
        } catch (DuplicateDocumentException e) {
            StoredDocument winner = repository.findBySha256(sha256).orElseThrow(() -> new IllegalStateException(
                    "el SHA-256 " + sha256 + " ya estaba guardado, pero no se encuentra el documento"));
            return duplicate(winner);
        }
        StoredDocument stored = new StoredDocument(document.id(), sha256, document.createdAt(), completed);
        LOG.info("Documento guardado: id={}", stored.id());
        return new SubmissionResult.Created(stored);
    }

    private static SubmissionResult duplicate(StoredDocument document) {
        LOG.info("Documento duplicado: id={}", document.id());
        return new SubmissionResult.Duplicate(document);
    }

    /** SHA-256 del contenido en hexadecimal en minúscula. */
    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("la JVM no tiene SHA-256", e);
        }
    }
}
