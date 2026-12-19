package com.techflow.module.search;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SearchMapper {
    record Row(long id, String title, String summary, String content, long categoryId, String categoryName,
               String authorName, double hotScore, LocalDateTime publishedAt, int version) {}

    String SELECT = """
        SELECT a.id,a.title,a.summary,a.content_md,a.category_id,c.name,u.nickname,a.hot_score,a.published_at,a.version
        FROM article a JOIN category c ON a.category_id=c.id JOIN sys_user u ON a.author_id=u.id
        """;
    String WHERE = """
        WHERE a.deleted=0 AND a.status=1
        AND (LOCATE(#{q},a.title)>0 OR LOCATE(#{q},a.summary)>0 OR LOCATE(#{q},a.content_md)>0)
        <if test="categoryId != null">AND a.category_id=#{categoryId}</if>
        <if test="tag != null">
          AND EXISTS (SELECT 1 FROM article_tag x JOIN tag t ON x.tag_id=t.id WHERE x.article_id=a.id AND t.name=#{tag})
        </if>
        """;

    @Select("<script>SELECT COUNT(*) FROM article a " + WHERE + "</script>")
    long count(SearchService.Query query);

    @Select("<script>" + SELECT + WHERE + """
        ORDER BY
        <choose>
          <when test="sort == 'hot'">a.hot_score DESC,</when>
          <when test="sort == 'relevance'">
            (3*(LOCATE(#{q},a.title)>0) + 2*(LOCATE(#{q},a.summary)>0)) DESC,
          </when>
        </choose>
        a.published_at DESC,a.id DESC LIMIT #{pageSize} OFFSET #{offset}
        </script>
        """)
    List<Row> search(SearchService.Query query);

    @Select(SELECT + " WHERE a.id=#{id} AND a.deleted=0 AND a.status=1")
    Row published(long id);

    @Select("""
        SELECT id FROM article WHERE id>#{after}
        AND (#{all} OR updated_at >= NOW() - INTERVAL 1 HOUR) ORDER BY id LIMIT 100
        """)
    List<Long> batch(long after, boolean all);
}
