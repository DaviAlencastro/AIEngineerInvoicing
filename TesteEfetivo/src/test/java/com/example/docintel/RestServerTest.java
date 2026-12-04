package com.example.docintel;

import com.example.docintel.ai.AiGateway;
import com.example.docintel.processing.DocumentProcessor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;

/** Actual loopback HTTP server: validates multipart parsing, not just MockMvc. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.max-file-bytes=1024", "spring.main.banner-mode=off"})
class RestServerTest {
    private static final String ID = UUID.randomUUID().toString();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.data-dir", () -> Path.of("target", "http-" + ID).toAbsolutePath().toString());
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:http-" + ID + ";DB_CLOSE_DELAY=-1");
    }
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @MockitoBean AiGateway ai;
    @MockitoBean DocumentProcessor processor;
    record Response(int status, JsonNode body, String requestId) {}

    @Test void acceptsRealMultipartAndReturnsIndependentOversizeFailure() {
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("files", resource("valid.txt", "Valid synthetic business text.".getBytes(StandardCharsets.UTF_8)));
        parts.add("files", resource("oversized.txt", new byte[2048]));
        Response result = client().post().uri("/api/documents").contentType(MediaType.MULTIPART_FORM_DATA).body(parts)
                .exchange((request, response) -> new Response(response.getStatusCode().value(), json.readTree(response.getBody()), response.getHeaders().getFirst("X-Request-Id")));
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.requestId()).isNotBlank();
        assertThat(result.body().at("/results/0/status").asInt()).isEqualTo(202);
        assertThat(result.body().at("/results/1/status").asInt()).isEqualTo(413);
        assertThat(result.body().at("/results/1/error/code").asText()).isEqualTo("FILE_TOO_LARGE");
        assertThat(result.body().at("/results/0/document/storageName").isMissingNode()).isTrue();
    }

    @Test void createsConversationThroughActualHttpAndReturnsSafeValidationErrors() {
        JsonNode conversation = client().post().uri("/api/conversations").retrieve().body(JsonNode.class);
        assertThat(conversation.get("conversationId").asText()).isNotBlank();
        Response result = client().post().uri("/api/conversations/" + conversation.get("conversationId").asText() + "/questions")
                .contentType(MediaType.APPLICATION_JSON).body("{\"question\":\"\"}")
                .exchange((request, response) -> new Response(response.getStatusCode().value(), json.readTree(response.getBody()), response.getHeaders().getFirst("X-Request-Id")));
        assertThat(result.status()).isEqualTo(400);
        assertThat(result.body().get("code").asText()).isEqualTo("INVALID_REQUEST");
    }

    private RestClient client() { return RestClient.builder().baseUrl("http://127.0.0.1:" + port).build(); }
    private ByteArrayResource resource(String name, byte[] content) {
        return new ByteArrayResource(content) { @Override public String getFilename() { return name; } };
    }
}
