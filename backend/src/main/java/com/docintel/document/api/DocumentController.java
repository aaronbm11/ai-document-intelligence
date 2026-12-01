package com.docintel.document.api;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.PipelineResult;
import java.io.IOException;
import java.util.Objects;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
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
 * en Problem Details. Los mensajes de la respuesta salen en el idioma de la petición
 * ({@link LocaleContextHolder#getLocale()}, resuelto por {@link ApiLocaleResolver}). El controlador no registra nada
 * en el log.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentPipeline pipeline;
    private final ApiMessages messages;

    public DocumentController(DocumentPipeline pipeline, MessageSource messageSource) {
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.messages = new ApiMessages(Objects.requireNonNull(messageSource, "messageSource"));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentResponse> process(@RequestPart("file") MultipartFile file) throws IOException {
        PipelineResult result = pipeline.process(file.getBytes(), file.getOriginalFilename());
        return switch (result) {
            case PipelineResult.Completed completed -> ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(DocumentResponseMapper.toResponse(completed, messages, LocaleContextHolder.getLocale()));
            case PipelineResult.Rejected rejected -> throw new DocumentRejectedException(rejected.code());
            case PipelineResult.Failed failed -> throw new LlmFailureException(failed.stage(), failed.reason());
        };
    }
}
