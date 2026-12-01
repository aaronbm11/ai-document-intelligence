package com.docintel.document.api;

import com.docintel.processing.ProcessingProperties;
import jakarta.servlet.MultipartConfigElement;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Límites del multipart derivados de {@code docintel.processing.max-file-size}: el fichero puede medir como mucho ese
 * valor y la petición ese valor más {@value #REQUEST_OVERHEAD_BYTES} bytes para las cabeceras del multipart. El umbral
 * de escritura a disco ({@code fileSizeThreshold}) es igual al tamaño máximo del fichero: la parte subida se queda
 * siempre en memoria y el PDF del cliente no se escribe en un temporal (el propio límite acota la memoria). Al existir
 * este bean, la autoconfiguración de multipart de Spring Boot no crea el suyo, así que solo hay un sitio que cambiar.
 */
@Configuration
public class MultipartConfiguration {

    /** Margen de la petición sobre el tamaño máximo del fichero (1 MiB). */
    static final long REQUEST_OVERHEAD_BYTES = 1_048_576;

    @Bean
    MultipartConfigElement multipartConfigElement(ProcessingProperties processing) {
        long maxFileSize = processing.maxFileSizeBytes();
        return new MultipartConfigElement("", maxFileSize, maxFileSize + REQUEST_OVERHEAD_BYTES,
                Math.toIntExact(maxFileSize));
    }
}
