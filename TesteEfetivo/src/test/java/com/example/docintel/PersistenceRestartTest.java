package com.example.docintel;

import com.example.docintel.document.*;
import com.example.docintel.conversation.ConversationStore;
import com.example.docintel.processing.TextChunk;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class PersistenceRestartTest {
    @Test void persistsOriginalsAndVectorsWhileDiscardingConversationsAndInterruptedWork() throws Exception {
        Path root = Files.createDirectories(Path.of("target", "restart-" + UUID.randomUUID()).toAbsolutePath());
        UUID readyId;
        UUID interruptedId;
        UUID conversationId;
        try (var context = start(root)) {
            var repository = context.getBean(DocumentRepository.class);
            var storage = context.getBean(LocalDocumentStorage.class);
            readyId = register(repository, storage, "Ready text");
            repository.start(readyId);
            repository.complete(readyId, List.of(new TextChunk(UUID.randomUUID(), 0, "Ready text", null, 1, 1)),
                    List.of(new float[]{1, 0}), "a".repeat(64), 0, 10, null);
            interruptedId = register(repository, storage, "Interrupted text"); repository.start(interruptedId);
            conversationId = context.getBean(ConversationStore.class).create().conversationId();
        }
        try (var context = start(root)) {
            var repository = context.getBean(DocumentRepository.class);
            assertThat(repository.find(readyId).orElseThrow().state()).isEqualTo(DocumentRecord.State.READY);
            assertThat(repository.readyChunks()).hasSize(1);
            assertThat(repository.readyChunks().getFirst().embedding()).containsExactly(1, 0);
            var original = context.getBean(LocalDocumentStorage.class).resolve(repository.find(readyId).orElseThrow().storageName());
            assertThat(Files.readString(original)).isEqualTo("Ready text");
            assertThat(repository.find(interruptedId).orElseThrow().failureCode()).isEqualTo("PROCESSING_INTERRUPTED");
            assertThatThrownBy(() -> context.getBean(ConversationStore.class).get(conversationId)).extracting("code").isEqualTo("CONVERSATION_NOT_FOUND");
        }
    }

    private ConfigurableApplicationContext start(Path root) {
        return new SpringApplicationBuilder(Application.class).web(WebApplicationType.NONE).run(
                "--app.data-dir=" + root, "--spring.datasource.url=jdbc:h2:file:" + root.resolve("database/intelligence") + ";DB_CLOSE_ON_EXIT=FALSE",
                "--spring.main.banner-mode=off", "--logging.level.root=WARN");
    }

    private UUID register(DocumentRepository repository, LocalDocumentStorage storage, String text) throws Exception {
        var staged = storage.stage(new MockMultipartFile("files", "synthetic.txt", "text/plain", text.getBytes(StandardCharsets.UTF_8)));
        UUID id = UUID.randomUUID();
        String name = storage.commit(staged, id);
        repository.insert(id, "synthetic.txt", "text/plain", staged.size(), staged.sha256(), name);
        return id;
    }
}
