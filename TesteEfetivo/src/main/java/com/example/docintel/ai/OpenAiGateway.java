package com.example.docintel.ai;

import com.example.docintel.document.LocalDocumentStorage;
import com.example.docintel.shared.ApiException;
import com.example.docintel.shared.AppProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;

@Component
public class OpenAiGateway implements AiGateway {
    private final AppProperties.Ai settings;
    private volatile OpenAiApi api;
    private volatile OpenAiChatModel chat;
    private volatile OpenAiEmbeddingModel embedding;

    public OpenAiGateway(AppProperties properties) { settings = properties.ai(); }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (settings.embeddingModel() == null || settings.embeddingModel().isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EMBEDDING_MODEL_NOT_CONFIGURED",
                    "Configure EMBEDDING_MODEL with a model supported by the proxy.");
        }
        return execute(() -> embedding().embed(texts));
    }

    @Override
    public String generate(String system, String user) {
        if (settings.chatModel() == null || settings.chatModel().isBlank()) throw configuration();
        return execute(() -> {
            var response = chat().call(new Prompt(List.of(new SystemMessage(system), new UserMessage(user))));
            if (response == null || response.getResult() == null || response.getResult().getOutput() == null
                    || response.getResult().getOutput().getText() == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_PROVIDER_RESPONSE", "Provider returned no usable text.");
            }
            return response.getResult().getOutput().getText();
        });
    }

    @Override
    public String embeddingFingerprint() {
        String input = settings.baseUrl() + "\n" + embeddingsPath() + "\n" + settings.embeddingModel();
        return HexFormat.of().formatHex(LocalDocumentStorage.sha256().digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    private synchronized OpenAiApi api() {
        if (api != null) return api;
        if (settings.baseUrl() == null || settings.baseUrl().isBlank() || settings.apiKey() == null || settings.apiKey().isBlank()) throw configuration();
        URI uri;
        try { uri = URI.create(settings.baseUrl()); }
        catch (IllegalArgumentException ex) { throw configuration(); }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !("https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && isLoopback(uri.getHost())))) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INVALID_PROVIDER_URL", "Use HTTPS, or HTTP only for a loopback proxy.");
        }
        HttpClient client = HttpClient.newBuilder().connectTimeout(settings.timeout()).followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(settings.timeout());
        api = OpenAiApi.builder().baseUrl(settings.baseUrl().replaceAll("/+$", "")).apiKey(settings.apiKey())
                .completionsPath(chatPath()).embeddingsPath(embeddingsPath())
                .restClientBuilder(RestClient.builder().requestFactory(factory)).responseErrorHandler(new SafeErrorHandler()).build();
        return api;
    }

    private synchronized OpenAiChatModel chat() {
        if (chat == null) {
            var options = OpenAiChatOptions.builder().model(settings.chatModel());
            if (settings.temperature() != null) options.temperature(settings.temperature());
            if (settings.maxTokens() != null) options.maxTokens(settings.maxTokens());
            else if (settings.maxCompletionTokens() != null) options.maxCompletionTokens(settings.maxCompletionTokens());
            chat = OpenAiChatModel.builder().openAiApi(api()).defaultOptions(options.build()).retryTemplate(noRetry()).build();
        }
        return chat;
    }

    private synchronized OpenAiEmbeddingModel embedding() {
        if (embedding == null) embedding = new OpenAiEmbeddingModel(api(), MetadataMode.NONE,
                OpenAiEmbeddingOptions.builder().model(settings.embeddingModel()).build(), noRetry());
        return embedding;
    }

    private RetryTemplate noRetry() { return RetryTemplate.builder().maxAttempts(1).build(); }
    private String prefix() { return settings.baseUrl() != null && settings.baseUrl().replaceAll("/+$", "").endsWith("/v1") ? "" : "/v1"; }
    private String chatPath() { return settings.chatPath() != null && !settings.chatPath().isBlank() ? settings.chatPath() : prefix() + "/chat/completions"; }
    private String embeddingsPath() { return settings.embeddingsPath() != null && !settings.embeddingsPath().isBlank() ? settings.embeddingsPath() : prefix() + "/embeddings"; }
    private boolean isLoopback(String host) { return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("::1"); }
    private ApiException configuration() { return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_NOT_CONFIGURED", "Configure LLM_BASE_URL, LLM_API_KEY and LLM_MODEL."); }

    private <T> T execute(Supplier<T> operation) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try { return operation.get(); }
            catch (ApiException ex) { throw ex; }
            catch (RuntimeException ex) {
                UpstreamFailure upstream = findCause(ex, UpstreamFailure.class);
                boolean transientFailure = upstream != null ? upstream.transientFailure : findCause(ex, ResourceAccessException.class) != null;
                if (!transientFailure || attempt == 2) {
                    String code = upstream != null && (upstream.status == 401 || upstream.status == 403) ? "PROVIDER_AUTHENTICATION_FAILED"
                            : upstream != null && upstream.status == 400 ? "PROVIDER_REQUEST_REJECTED" : "PROVIDER_UNAVAILABLE";
                    throw new ApiException(HttpStatus.BAD_GATEWAY, code, "AI provider request failed; check configuration or availability.");
                }
                try { Thread.sleep(250L * (1L << attempt)); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REQUEST_INTERRUPTED", "AI request was interrupted.");
                }
            }
        }
        throw new IllegalStateException("Unreachable retry state.");
    }

    private <T extends Throwable> T findCause(Throwable ex, Class<T> type) {
        for (Throwable current = ex; current != null; current = current.getCause()) if (type.isInstance(current)) return type.cast(current);
        return null;
    }

    private static class UpstreamFailure extends RuntimeException {
        final int status;
        final boolean transientFailure;
        UpstreamFailure(int status) {
            super("AI provider rejected the request.");
            this.status = status;
            transientFailure = status == 408 || status == 429 || status >= 500;
        }
    }

    private static class SafeErrorHandler implements ResponseErrorHandler {
        @Override public boolean hasError(ClientHttpResponse response) throws IOException { return !response.getStatusCode().is2xxSuccessful(); }
        @Override public void handleError(URI url, org.springframework.http.HttpMethod method, ClientHttpResponse response) throws IOException {
            throw new UpstreamFailure(response.getStatusCode().value());
        }
    }
}
