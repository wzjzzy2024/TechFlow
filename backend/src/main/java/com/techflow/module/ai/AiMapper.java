package com.techflow.module.ai;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AiMapper {
    class Session {
        public Long id;
        public long userId;
        public String title;
        public String mode;
        public LocalDateTime updatedAt;
    }

    class Message {
        public Long id;
        public long sessionId;
        public String role;
        public String content;
        public String citationsJson;
        public String toolCallsJson;
        public int tokenUsage;
        public LocalDateTime createdAt;
    }

    @Insert("INSERT INTO ai_session(user_id,title,mode) VALUES(#{userId},#{title},#{mode})")
    @Options(useGeneratedKeys=true,keyProperty="id")
    int create(Session session);

    @Select("SELECT * FROM ai_session WHERE user_id=#{user} ORDER BY updated_at DESC,id DESC")
    List<Session> sessions(long user);

    @Select("SELECT * FROM ai_session WHERE user_id=#{user} AND id=#{id}")
    Session owned(long id, long user);

    @Update("UPDATE ai_session SET updated_at=NOW() WHERE id=#{id} AND user_id=#{user}")
    int touch(long id, long user);

    @Insert("""
        INSERT INTO ai_message(session_id,role,content,citations_json,tool_calls_json,token_usage)
        VALUES(#{sessionId},#{role},#{content},#{citationsJson},#{toolCallsJson},#{tokenUsage})
        """)
    @Options(useGeneratedKeys=true,keyProperty="id")
    int save(Message message);

    @Select("""
        SELECT m.* FROM ai_message m JOIN ai_session s ON m.session_id=s.id
        WHERE s.id=#{id} AND s.user_id=#{user} ORDER BY m.id
        """)
    List<Message> messages(long id, long user);

    record Activity(long articleId, String title, String actionType, int durationSec, LocalDateTime createdAt) {}

    @Select("""
        SELECT a.id,a.title,b.action_type,COALESCE(b.duration_sec,0),b.created_at
        FROM user_behavior b JOIN article a ON b.article_id=a.id
        WHERE b.user_id=#{user} AND b.created_at>=DATE_SUB(NOW(), INTERVAL #{days} DAY)
          AND a.deleted=0 AND a.status=1 ORDER BY b.created_at DESC,b.id DESC LIMIT #{limit}
        """)
    List<Activity> history(long user, int days, int limit);
}
