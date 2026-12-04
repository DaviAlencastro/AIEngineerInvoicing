package com.example.docintel.conversation;

import com.example.docintel.shared.ApiException;
import com.example.docintel.shared.AppProperties;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class ConversationService {
    private static final Logger LOG = LoggerFactory.getLogger(ConversationService.class);
    private final ConversationStore store;
    private final QuestionAnswerer answerer;
    private final AppProperties properties;
    private final Semaphore questionSlots = new Semaphore(5);

    public ConversationService(ConversationStore store, QuestionAnswerer answerer, AppProperties properties) {
        this.store = store;
        this.answerer = answerer;
        this.properties = properties;
    }

    public ConversationStore.View create() { return store.create(); }
    public ConversationStore.View get(UUID id) { return store.get(id); }

    public Answer ask(UUID id, String question) {
        if (question == null || question.isBlank() || question.length() > properties.questionMaxCharacters()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_QUESTION", "Provide a nonempty question of at most 2000 characters.");
        }
        var conversation = store.acquire(id);
        boolean acquired = false;
        long start = System.nanoTime();
        try {
            acquired = questionSlots.tryAcquire();
            if (!acquired) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "QUESTION_CAPACITY_REACHED", "Five questions are already running; try again later.");
            Answer answer = answerer.answer(id, question.strip(), store.history(conversation));
            store.append(conversation, question.strip(), answer);
            LOG.info("conversation={} status={} references={} elapsedMs={}", id, answer.status(), answer.references().size(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            return answer;
        } finally {
            if (acquired) questionSlots.release();
            store.release(conversation);
        }
    }
}
