package com.techflow.module.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.user.UserService;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiSessionService {
    private final AiMapper mapper;
    private final ObjectMapper json;

    public AiSessionService(AiMapper mapper, ObjectMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    public record Create(@NotBlank @Pattern(regexp="CHAT|RAG|AGENT") String mode,
                         @NotBlank @Size(max=128) String title) {}
    public record SessionView(long id, String title, String mode, Instant updatedAt) {}
    public record MessageView(long id, String role, String content, JsonNode citations, JsonNode toolCalls,
                              int tokenUsage, Instant createdAt) {}

    public SessionView create(Create input) {
        var row = new AiMapper.Session();
        row.userId = SecurityUtils.getCurrentUserId();
        row.title = input.title();
        row.mode = input.mode();
        mapper.create(row);
        return view(require(row.id));
    }

    public List<SessionView> list() {
        return mapper.sessions(SecurityUtils.getCurrentUserId()).stream().map(this::view).toList();
    }

    private SessionView view(AiMapper.Session row) {
        return new SessionView(row.id, row.title, row.mode, UserService.utc(row.updatedAt));
    }

    private AiMapper.Session require(long id) {
        var session = mapper.owned(id, SecurityUtils.getCurrentUserId());
        if (session == null) throw new BizException(ErrorCode.NOT_FOUND);
        return session;
    }

    public List<MessageView> messages(long id) throws JsonProcessingException {
        require(id);
        var result = new ArrayList<MessageView>();
        for (var row : mapper.messages(id, SecurityUtils.getCurrentUserId())) {
            result.add(new MessageView(row.id, row.role, row.content,
                json.readTree(row.citationsJson == null ? "[]" : row.citationsJson),
                json.readTree(row.toolCallsJson == null ? "[]" : row.toolCallsJson),
                row.tokenUsage, UserService.utc(row.createdAt)));
        }
        return result;
    }

    @Transactional(rollbackFor=Exception.class)
    public long save(long id, String mode, String role, String content, List<?> citations, List<?> calls, int tokens)
            throws JsonProcessingException {
        var session = require(id);
        if (!session.mode.equals(mode)) throw new BizException(ErrorCode.INVALID, "会话模式不匹配");
        var message = new AiMapper.Message();
        message.sessionId = id;
        message.role = role;
        message.content = content;
        message.citationsJson = json.writeValueAsString(citations);
        message.toolCallsJson = json.writeValueAsString(calls);
        message.tokenUsage = tokens;
        mapper.save(message);
        mapper.touch(id, session.userId);
        return message.id;
    }
}
