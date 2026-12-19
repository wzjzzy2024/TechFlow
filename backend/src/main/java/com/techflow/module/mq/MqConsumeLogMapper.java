package com.techflow.module.mq;

import org.apache.ibatis.annotations.*;

@Mapper
public interface MqConsumeLogMapper {
    @Insert("INSERT INTO mq_consume_log(msg_id,consumer_group,status) VALUES(#{id},#{group},1)")
    int record(String id, String group);

    @Select("SELECT EXISTS(SELECT 1 FROM mq_consume_log WHERE msg_id=#{id} AND consumer_group=#{group} AND status=1)")
    boolean processed(String id, String group);

    @Insert("""
        INSERT INTO notification(user_id,type,title,content,ref_id)
        VALUES(#{user},#{type},#{title},#{content},#{id})
        """)
    int notifyUser(long user, String type, String title, String content, long id);

    @Update("""
        UPDATE article SET hot_score=GREATEST(0,hot_score+#{points})
        WHERE id=#{id} AND status=1 AND deleted=0
        """)
    int score(long id, int points);
}
