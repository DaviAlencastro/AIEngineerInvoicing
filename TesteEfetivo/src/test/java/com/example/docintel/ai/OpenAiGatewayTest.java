package com.example.docintel.ai;

import com.example.docintel.TestProperties;
import com.example.docintel.shared.AppProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class OpenAiGatewayTest {
    private HttpServer server;
    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void usesConfiguredV1BaseWithoutDuplicatingPath() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", exchange -> {
            calls.incrementAndGet();
            byte[] response = "{\"object\":\"list\",\"data\":[{\"object\":\"embedding\",\"index\":0,\"embedding\":[1,0]}],\"model\":\"test-embedding\",\"usage\":{\"prompt_tokens\":1,\"total_tokens\":1}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        var gateway = new OpenAiGateway(properties("/v1"));
        assertThat(gateway.embed(List.of("Synthetic text")).getFirst()).containsExactly(1, 0);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void retriesTransientErrorsAtMostTwiceAndDoesNotLeakProviderBody() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        serveError(calls, 429);
        var gateway = new OpenAiGateway(properties(""));
        assertThatThrownBy(() -> gateway.embed(List.of("Synthetic text"))).extracting("code").isEqualTo("PROVIDER_UNAVAILABLE");
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test void doesNotRetryAuthenticationErrors() throws Exception {
        AtomicInteger calls = new AtomicInteger(); serveError(calls, 401);
        assertThatThrownBy(() -> new OpenAiGateway(properties("")).embed(List.of("Synthetic text")))
                .hasMessageNotContaining("sensitive-upstream-body").extracting("code").isEqualTo("PROVIDER_AUTHENTICATION_FAILED");
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void requiresExplicitEmbeddingModelRatherThanUsingChatModel() {
        var defaults = TestProperties.at(Path.of("target/test"));
        var ai = new AppProperties.Ai("http://127.0.0.1:9", "test", "chat-model", "", "", "", Duration.ofSeconds(1), null, null, 1000);
        assertThatThrownBy(() -> new OpenAiGateway(withAi(defaults, ai)).embed(List.of("Text")))
                .extracting("code").isEqualTo("EMBEDDING_MODEL_NOT_CONFIGURED");
    }

    @Test void boundsTransportTimeoutAndReturnsSafeProviderError() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", exchange -> {
            try { Thread.sleep(500); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        var ai = new AppProperties.Ai("http://127.0.0.1:" + server.getAddress().getPort(), "synthetic-key",
                "test-chat", "test-embedding", "", "", Duration.ofMillis(100), null, null, 1000);
        var gateway = new OpenAiGateway(withAi(TestProperties.at(Path.of("target/test")), ai));
        assertThatThrownBy(() -> gateway.embed(List.of("Synthetic text"))).extracting("code").isEqualTo("PROVIDER_UNAVAILABLE");
    }

    private void serveError(AtomicInteger calls, int status) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", exchange -> {
            calls.incrementAndGet(); byte[] bytes = "sensitive-upstream-body".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start();
    }

    private AppProperties properties(String suffix) {
        var ai = new AppProperties.Ai("http://127.0.0.1:" + server.getAddress().getPort() + suffix,
                "synthetic-key", "test-chat", "test-embedding", "", "", Duration.ofSeconds(2), null, null, 1000);
        return withAi(TestProperties.at(Path.of("target/test")), ai);
    }

    private AppProperties withAi(AppProperties p, AppProperties.Ai ai) {
        return new AppProperties(p.dataDir(), p.maxDocuments(), p.maxFileBytes(), p.maxPages(), p.maxCharacters(),
                p.chunkCharacters(), p.chunkOverlap(), p.retrievalTopK(), p.retrievalMinScore(), p.retrievalRelativeScore(), p.evidenceTokenBudget(),
                p.historyTokenBudget(), p.questionMaxCharacters(), p.maxConversations(), p.conversationTtl(), p.maxHistoryTurns(), ai);
    }
}
