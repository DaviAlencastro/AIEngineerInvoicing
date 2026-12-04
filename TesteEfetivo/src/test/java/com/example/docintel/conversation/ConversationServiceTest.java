package com.example.docintel.conversation;

import com.example.docintel.TestProperties;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConversationServiceTest {
    @Test void enforcesFiveGlobalSlotsAndOneQuestionPerConversationThenReleasesSlots() throws Exception {
        var properties = TestProperties.at(Path.of("target/test"));
        var store = new ConversationStore(properties);
        var answerer = mock(QuestionAnswerer.class);
        var service = new ConversationService(store, answerer, properties);
        CountDownLatch entered = new CountDownLatch(5);
        CountDownLatch release = new CountDownLatch(1);
        when(answerer.answer(any(), anyString(), anyList())).thenAnswer(call -> {
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test latch timeout.");
            return new Answer(call.getArgument(0), Answer.Status.INSUFFICIENT_EVIDENCE, "Insufficient evidence.", List.of());
        });
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) ids.add(service.create().conversationId());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = ids.subList(0, 5).stream().map(id -> pool.submit(() -> service.ask(id, "Question"))).toList();
            try {
                assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> service.ask(ids.getFirst(), "Concurrent follow-up")).extracting("code").isEqualTo("CONVERSATION_BUSY");
                assertThatThrownBy(() -> service.ask(ids.getLast(), "Sixth question")).extracting("code").isEqualTo("QUESTION_CAPACITY_REACHED");
            } finally { release.countDown(); }
            for (var future : futures) assertThat(future.get(3, TimeUnit.SECONDS).status()).isEqualTo(Answer.Status.INSUFFICIENT_EVIDENCE);
        }
        assertThat(service.ask(ids.getLast(), "Now available")).isNotNull();
    }

    @Test void providerFailureDoesNotAppendAnAnswerOrLeaveConversationLocked() {
        var properties = TestProperties.at(Path.of("target/test"));
        var store = new ConversationStore(properties);
        var answerer = mock(QuestionAnswerer.class);
        var service = new ConversationService(store, answerer, properties);
        UUID id = service.create().conversationId();
        when(answerer.answer(any(), anyString(), anyList())).thenThrow(new com.example.docintel.shared.ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "PROVIDER_UNAVAILABLE", "Provider failed."));
        assertThatThrownBy(() -> service.ask(id, "Question")).extracting("code").isEqualTo("PROVIDER_UNAVAILABLE");
        assertThat(service.get(id).turns()).isEmpty();
        var lock = store.acquire(id); store.release(lock);
    }
}
