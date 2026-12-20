package com.techflow.module.behavior;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface BehaviorMapper {
    @Insert("""
        INSERT INTO user_behavior(user_id,article_id,action_type,keyword,duration_sec)
        VALUES(#{user},#{input.articleId},#{input.actionType},#{input.keyword},COALESCE(#{input.durationSec},0))
        """)
    void insert(long user, RecommendService.Action input);

    record Interest(String name, long weight) {}
    @Select("""
        SELECT t.name, SUM(CASE b.action_type WHEN 'STUDY' THEN 3 WHEN 'FAVORITE' THEN 3
                        WHEN 'LIKE' THEN 2 WHEN 'COMMENT' THEN 2 ELSE 1 END) AS weight
        FROM user_behavior b JOIN article a ON a.id=b.article_id AND a.deleted=0 AND a.status=1
        JOIN article_tag atg ON atg.article_id=b.article_id JOIN tag t ON t.id=atg.tag_id
        WHERE b.user_id=#{user} AND b.created_at >= NOW() - INTERVAL 30 DAY GROUP BY t.name
        """)
    List<Interest> interests(long user);

    @Select("SELECT COUNT(*) FROM sys_user WHERE deleted=0")
    long users();

    @Select("SELECT COUNT(*) FROM article WHERE deleted=0 AND status=1")
    long articles();

    @Select("SELECT COUNT(*) FROM ai_message WHERE role='user' AND created_at>=CURDATE()")
    long calls();
}
