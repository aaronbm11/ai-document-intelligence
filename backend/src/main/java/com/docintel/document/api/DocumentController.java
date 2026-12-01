package com.docintel.document.api;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.PipelineResult;
import java.io.IOException;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * API REST síncrona de documentos. {@code POST /api/documents} recibe un PDF en la parte {@code file} de un
 * {@code multipart/form-data}, lo lleva por el {@link DocumentPipeline} y responde 200 con el resultado completo. Un
 * PDF rechazado o un fallo del LLM se traducen a excepciones propias que {@link DocumentApiExceptionHandler} convierte
 * en Problem Details. El controlador no registra nada en el log.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentPipeline pipeline;

    public DocumentController(DocumentPipeline pipeline) {
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> process(@RequestPart("file") MultipartFile file) throws IOException {
        PipelineResult result = pipeline.process(file.getBytes(), file.getOriginalFilename());
        return switch (result) {
            case PipelineResult.Completed completed -> ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(DocumentResponseMapper.toResponse(completed));
            case PipelineResult.Rejected rejected -> throw new DocumentRejectedException(rejected.code());
            case PipelineResult.Failed failed -> throw new LlmFailureException(failed.stage(), failed.reason());
        };
    }
}
