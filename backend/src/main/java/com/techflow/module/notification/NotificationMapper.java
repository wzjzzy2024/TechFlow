package com.techflow.module.notification;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface NotificationMapper {
    record Row(long id, String type, String title, String content, Long refId, int isRead, LocalDateTime createdAt) {}
    String FILTER = " WHERE user_id=#{user} <if test='state != null'>AND is_read=#{state}</if> ";

    @Select("<script>SELECT COUNT(*) FROM notification" + FILTER + "</script>")
    long count(long user, Integer state);

    @Select("<script>SELECT id,type,title,content,ref_id,is_read,created_at FROM notification" + FILTER
        + "ORDER BY created_at DESC,id DESC LIMIT #{size} OFFSET #{offset}</script>")
    List<Row> list(long user, Integer state, long offset, int size);

    @Update("UPDATE notification SET is_read=1 WHERE id=#{id} AND user_id=#{user}")
    int read(long user, long id);

    @Update("UPDATE notification SET is_read=1 WHERE user_id=#{user} AND is_read=0")
    int readAll(long user);
}
