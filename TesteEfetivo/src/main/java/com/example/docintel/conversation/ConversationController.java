package com.example.docintel.conversation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
    public record QuestionRequest(@NotBlank @Size(max = 2000) String question) {}
    private final ConversationService conversations;
    public ConversationController(ConversationService conversations) { this.conversations = conversations; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationStore.View create() { return conversations.create(); }

    @GetMapping("/{id}")
    public ConversationStore.View get(@PathVariable UUID id) { return conversations.get(id); }

    @PostMapping("/{id}/questions")
    public Answer ask(@PathVariable UUID id, @Valid @RequestBody QuestionRequest request) {
        return conversations.ask(id, request.question());
    }
}
