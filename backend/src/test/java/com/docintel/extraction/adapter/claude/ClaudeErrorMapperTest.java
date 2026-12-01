package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.anthropic.errors.AnthropicIoException;
import com.docintel.extraction.ExtractionFailureReason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ClaudeErrorMapperTest {

    // Spec: claude-extraction / Requirement: Errores HTTP y de red
    @ParameterizedTest
    @CsvSource({
        "400, REQUEST_REJECTED",
        "401, AUTHENTICATION_FAILED",
        "403, AUTHENTICATION_FAILED",
        "404, REQUEST_REJECTED",
        "413, REQUEST_REJECTED",
        "418, REQUEST_REJECTED",
        "422, REQUEST_REJECTED",
        "429, RATE_LIMITED",
        "500, PROVIDER_UNAVAILABLE",
        "503, PROVIDER_UNAVAILABLE",
        "529, PROVIDER_UNAVAILABLE"
    })
    void motivoSegunElCodigoHttp(int status, ExtractionFailureReason expected) {
        assertThat(ClaudeErrorMapper.reasonForStatus(status)).isEqualTo(expected);
    }

    // Spec: claude-extraction / Requirement: Clave API
    @Test
    void laClaveSeSustituyePorAsteriscosEnLosMensajesExternos() {
        String key = "sk-ant-test-0000";
        ClaudeErrorMapper.Failure io = ClaudeErrorMapper.map(
                new AnthropicIoException("fallo con " + key + " dentro"), key);
        ClaudeErrorMapper.Failure other = ClaudeErrorMapper.map(
                new IllegalArgumentException("Unexpected char 0x0d at 16 in X-Api-Key value: " + key + "\r"), key);
        ClaudeErrorMapper.Failure unreadable = ClaudeErrorMapper.unreadableBody(
                new IllegalStateException(key), key);

        for (ClaudeErrorMapper.Failure failure : new ClaudeErrorMapper.Failure[] {io, other, unreadable}) {
            assertThat(failure.message()).doesNotContain(key);
            assertThat(failure.sdkMessage()).doesNotContain(key).contains("***");
        }
        assertThat(ClaudeErrorMapper.mask("a " + key + " b " + key, key)).isEqualTo("a *** b ***");
        assertThat(ClaudeErrorMapper.mask("sin clave", null)).isEqualTo("sin clave");
        assertThat(ClaudeErrorMapper.mask("texto", "  ")).isEqualTo("texto");
    }
}
