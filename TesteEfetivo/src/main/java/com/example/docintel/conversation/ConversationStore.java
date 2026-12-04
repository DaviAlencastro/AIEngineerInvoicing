package com.example.docintel.conversation;

import com.example.docintel.shared.ApiException;
import com.example.docintel.shared.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ConversationStore {
    public record Turn(String question, Answer response, Instant createdAt) {}
    public record View(UUID conversationId, Instant createdAt, Instant lastActivity, List<Turn> turns) {}
    public static class Conversation {
        final UUID id = UUID.randomUUID();
        final Instant createdAt;
        Instant lastActivity;
        final List<Turn> turns = new ArrayList<>();
        final AtomicBoolean busy = new AtomicBoolean();
        Conversation(Instant now) { createdAt = now; lastActivity = now; }
    }
    private final Map<UUID, Conversation> conversations = new LinkedHashMap<>();
    private final AppProperties properties;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public ConversationStore(AppProperties properties) { this(properties, Clock.systemUTC()); }
    ConversationStore(AppProperties properties, Clock clock) { this.properties = properties; this.clock = clock; }

    public synchronized View create() {
        expire();
        if (conversations.size() >= properties.maxConversations()) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "CONVERSATION_LIMIT_REACHED", "Conversation capacity reached; wait for inactive conversations to expire.");
        Conversation conversation = new Conversation(clock.instant());
        conversations.put(conversation.id, conversation);
        return view(conversation);
    }

    public synchronized View get(UUID id) {
        Conversation conversation = lookup(id);
        conversation.lastActivity = clock.instant();
        return view(conversation);
    }

    public synchronized Conversation acquire(UUID id) {
        Conversation conversation = lookup(id);
        if (!conversation.busy.compareAndSet(false, true)) throw new ApiException(HttpStatus.CONFLICT, "CONVERSATION_BUSY", "A question is already running in this conversation.");
        conversation.lastActivity = clock.instant();
        return conversation;
    }

    public synchronized List<Turn> history(Conversation conversation) { return List.copyOf(conversation.turns); }

    public synchronized void append(Conversation conversation, String question, Answer answer) {
        conversation.turns.add(new Turn(question, answer, clock.instant()));
        while (conversation.turns.size() > properties.maxHistoryTurns()) conversation.turns.removeFirst();
        conversation.lastActivity = clock.instant();
    }

    public synchronized void release(Conversation conversation) {
        conversation.lastActivity = clock.instant();
        conversation.busy.set(false);
    }

    private Conversation lookup(UUID id) {
        expire();
        Conversation conversation = conversations.get(id);
        if (conversation == null) throw new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "Conversation not found; it may have expired or the application restarted.");
        return conversation;
    }

    private void expire() {
        Instant cutoff = clock.instant().minus(properties.conversationTtl());
        conversations.values().removeIf(conversation -> !conversation.busy.get() && !conversation.lastActivity.isAfter(cutoff));
    }

    private View view(Conversation conversation) { return new View(conversation.id, conversation.createdAt, conversation.lastActivity, List.copyOf(conversation.turns)); }
}
