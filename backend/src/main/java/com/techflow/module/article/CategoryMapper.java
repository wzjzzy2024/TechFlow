package com.techflow.module.article;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CategoryMapper {
    record Row(long id, String name, String slug, int sortOrder, long articleCount) {}

    @Select("""
        SELECT c.id,c.name,c.slug,c.sort_order,COUNT(a.id) AS article_count FROM category c
        LEFT JOIN article a ON a.category_id=c.id AND a.status=1 AND a.deleted=0
        GROUP BY c.id,c.name,c.slug,c.sort_order ORDER BY c.sort_order,c.id
        """)
    List<Row> list();

    @Select("""
        SELECT c.id,c.name,c.slug,c.sort_order,
        (SELECT COUNT(*) FROM article a WHERE a.category_id=c.id AND a.status=1 AND a.deleted=0) AS article_count
        FROM category c WHERE c.id=#{id}
        """)
    Row get(long id);

    @Select("SELECT EXISTS (SELECT 1 FROM category WHERE id=#{id})")
    boolean exists(long id);

    class InsertRow {
        public Long id;
        public String name;
        public String slug;
        public int sortOrder;
    }

    @Insert("INSERT INTO category(name,slug,sort_order) VALUES(#{name},#{slug},#{sortOrder})")
    @Options(useGeneratedKeys=true,keyProperty="id")
    int insert(InsertRow row);

    @Update("UPDATE category SET name=#{name},slug=#{slug},sort_order=#{sortOrder} WHERE id=#{id}")
    int update(long id, String name, String slug, int sortOrder);
}
