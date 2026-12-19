package com.techflow.module.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.techflow.common.annotation.RateLimit;
import com.techflow.common.api.Result;
import com.techflow.module.ai.AiSessionService.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/ai")
public class AiController {
    private final AiSessionService sessions;
    private final AiChatService chat;

    public AiController(AiSessionService sessions, AiChatService chat) {
        this.sessions = sessions;
        this.chat = chat;
    }

    @PostMapping("/sessions")
    public Result<SessionView> create(@Valid @RequestBody Create input) { return Result.ok(sessions.create(input)); }

    @GetMapping("/sessions")
    public Result<List<SessionView>> list() { return Result.ok(sessions.list()); }

    @GetMapping("/sessions/{sessionId}/messages")
    public Result<List<MessageView>> messages(@PathVariable long sessionId) throws JsonProcessingException {
        return Result.ok(sessions.messages(sessionId));
    }

    @PostMapping(value="/chat/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(key="ai", limit=10, windowSeconds=60)
    public SseEmitter stream(@Valid @RequestBody AiChatService.Question question) throws JsonProcessingException {
        return chat.stream(question);
    }
}
