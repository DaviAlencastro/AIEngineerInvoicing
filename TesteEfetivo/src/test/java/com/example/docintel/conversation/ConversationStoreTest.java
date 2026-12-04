package com.example.docintel.conversation;

import com.example.docintel.TestProperties;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ConversationStoreTest {
    @Test void expiresInactiveConversationsWithoutExpiringRunningRequests() {
        MutableClock clock = new MutableClock();
        ConversationStore store = new ConversationStore(TestProperties.at(Path.of("target/test")), clock);
        var first = store.create();
        var running = store.acquire(first.conversationId());
        clock.now = clock.now.plusSeconds(3601);
        assertThat(store.get(first.conversationId())).isNotNull();
        store.release(running);
        clock.now = clock.now.plusSeconds(3601);
        assertThatThrownBy(() -> store.get(first.conversationId())).extracting("code").isEqualTo("CONVERSATION_NOT_FOUND");
    }

    @Test void enforcesCapacityConcurrencyAndHistoryLimit() {
        ConversationStore store = new ConversationStore(TestProperties.at(Path.of("target/test")));
        var first = store.create();
        var conversation = store.acquire(first.conversationId());
        assertThatThrownBy(() -> store.acquire(first.conversationId())).extracting("code").isEqualTo("CONVERSATION_BUSY");
        for (int i = 0; i < 12; i++) store.append(conversation, "Question " + i,
                new Answer(first.conversationId(), Answer.Status.INSUFFICIENT_EVIDENCE, "No evidence.", List.of()));
        store.release(conversation);
        assertThat(store.get(first.conversationId()).turns()).hasSize(10);
        assertThat(store.get(first.conversationId()).turns().getFirst().question()).isEqualTo("Question 2");
        for (int i = 1; i < 20; i++) store.create();
        assertThatThrownBy(store::create).extracting("code").isEqualTo("CONVERSATION_LIMIT_REACHED");
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
