package com.techflow.module.interaction;

import org.apache.ibatis.annotations.*;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface InteractionMapper {
    @Insert("INSERT INTO article_like(article_id,user_id) VALUES(#{id},#{user})")
    int like(long id, long user);

    @Insert("INSERT INTO article_favorite(article_id,user_id) VALUES(#{id},#{user})")
    int favorite(long id, long user);

    @Delete("DELETE FROM article_like WHERE article_id=#{id} AND user_id=#{user}")
    int unlike(long id, long user);

    @Delete("DELETE FROM article_favorite WHERE article_id=#{id} AND user_id=#{user}")
    int unfavorite(long id, long user);

    @Update("""
        UPDATE article SET like_count=like_count+#{likes},favorite_count=favorite_count+#{favorites},
        comment_count=comment_count+#{comments} WHERE id=#{id}
        """)
    int counts(long id, int likes, int favorites, int comments);

    class Comment {
        public Long id;
        public long articleId;
        public long userId;
        public long parentId;
        public Long replyToUserId;
        public String content;
        public String nickname;
        public LocalDateTime createdAt;
    }

    @Insert("""
        INSERT INTO comment(article_id,user_id,parent_id,reply_to_user_id,content)
        VALUES(#{articleId},#{userId},#{parentId},#{replyToUserId},#{content})
        """)
    @Options(useGeneratedKeys=true,keyProperty="id")
    int insert(Comment comment);

    String VISIBLE = """
        SELECT c.*, u.nickname FROM comment c JOIN sys_user u ON u.id=c.user_id
        WHERE c.deleted=0 AND c.status=1
        """;

    @Select(VISIBLE + " AND c.id=#{id}")
    Comment get(long id);

    @Select(VISIBLE + " AND c.article_id=#{id} AND c.parent_id=0 ORDER BY c.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Comment> roots(long id, long offset, int size);

    @Select(VISIBLE + " AND c.parent_id=#{root} AND c.article_id=#{id} ORDER BY c.id")
    List<Comment> replies(long id, long root);

    @Select("SELECT COUNT(*) FROM comment WHERE article_id=#{id} AND parent_id=0 AND deleted=0 AND status=1")
    long total(long id);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM comment WHERE article_id=#{id} AND (id=#{root} OR parent_id=#{root})
            AND user_id=#{user} AND deleted=0 AND status=1)
        """)
    boolean participant(long id, long root, long user);

    @Update("UPDATE comment SET deleted=1 WHERE article_id=#{article} AND (id=#{id} OR parent_id=#{id}) AND deleted=0 AND status=1")
    int remove(long article, long id);
}
