package com.techflow.module.article;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ArticleMapper extends BaseMapper<Article> {
    @Select("SELECT EXISTS(SELECT 1 FROM article)")
    boolean hasRows();

    String FILTER = """
        FROM article a WHERE a.deleted=0 AND a.status=1
        <if test="category != null">AND a.category_id=#{category}</if>
        <if test="tag != null">AND EXISTS (
          SELECT 1 FROM article_tag atg JOIN tag t ON t.id=atg.tag_id WHERE atg.article_id=a.id AND t.name=#{tag}
        )</if>
        """;

    @Select("<script>SELECT COUNT(*) " + FILTER + "</script>")
    long total(Long category, String tag);

    @Select("""
        <script>SELECT a.id,a.author_id,a.category_id,a.title,a.summary,a.cover_url,a.status,
            a.view_count,a.like_count,a.favorite_count,a.comment_count,a.hot_score,a.published_at
        """ + FILTER + """
        ORDER BY <if test="hot">a.hot_score DESC,</if> a.published_at DESC,a.id DESC
        LIMIT #{size} OFFSET #{offset}</script>
        """)
    List<Article> list(Long category, String tag, boolean hot, long offset, int size);

    @Select("SELECT * FROM article WHERE id=#{id} AND deleted=0 FOR UPDATE")
    Article lock(long id);

    @Update("""
        UPDATE article SET category_id=#{categoryId}, title=#{title}, summary=#{summary}, content_md=#{contentMd},
        cover_url=#{coverUrl},status=#{status},published_at=#{publishedAt,jdbcType=TIMESTAMP},version=version+1
        WHERE id=#{id} AND deleted=0
        """)
    int edit(Article article);

    @Select("SELECT t.name FROM article_tag atg JOIN tag t ON t.id=atg.tag_id WHERE atg.article_id=#{id} ORDER BY t.id")
    List<String> tags(long id);

    @Insert("INSERT INTO tag (name) VALUES (#{name}) ON DUPLICATE KEY UPDATE name=name")
    int ensureTag(String name);

    @Insert("INSERT INTO article_tag (article_id, tag_id) SELECT #{id},id FROM tag WHERE name=#{name} ON DUPLICATE KEY UPDATE tag_id=article_tag.tag_id")
    int addTag(long id, String name);

    @Delete("DELETE FROM article_tag WHERE article_id=#{id}")
    int clearTags(long id);

    @Select("SELECT EXISTS (SELECT 1 FROM article_like WHERE article_id=#{id} AND user_id=#{userId})")
    boolean liked(long id, long userId);

    @Select("SELECT EXISTS (SELECT 1 FROM article_favorite WHERE article_id=#{id} AND user_id=#{userId})")
    boolean favorited(long id, long userId);
}
