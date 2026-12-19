package com.techflow;

import com.techflow.module.article.*;
import com.techflow.module.auth.*;
import com.techflow.module.interaction.*;
import com.techflow.module.user.*;
import io.jsonwebtoken.JwtException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class M1Test {
    @Autowired JwtTokenProvider jwt;
    @Autowired ArticleService articles;
    @Autowired InteractionService interactions;
    @Autowired UserMapper users;
    @Autowired JdbcTemplate db;
    @Value("${techflow.init-admin.username}") String admin;

    @Test
    void jwtParsingAndTypeIsolation() {
        SysUser user = users.findUsername(admin);
        var token = jwt.issue(user, "access");
        var claims = jwt.parse(token.value(), "access");
        assertEquals(user.id.longValue(), claims.userId());
        assertEquals(token.jti(), claims.jti());
        assertThrows(JwtException.class, () -> jwt.parse(token.value(), "refresh"));
        assertThrows(JwtException.class, () -> jwt.parse(token.value() + ".invalid", "access"));
    }

    private long publish(long user, String tag) {
        return articles.create(new ArticleService.Write("分页测试", 1L, List.of(tag),
            "仅在测试事务中可见", "## 示例", null, 1), user).id();
    }

    @Test
    void articlePagination() {
        long id = users.findUsername(admin).id;
        String tag = java.util.UUID.randomUUID().toString().substring(0, 24);
        long first = publish(id, tag);
        long second = publish(id, tag);
        var page = articles.list(1, 1, 1L, tag, "latest");
        assertEquals(2, page.total());
        assertTrue(page.hasMore());
        assertEquals(second, page.items().getFirst().id());
        var last = articles.list(2, 1, 1L, tag, "latest");
        assertFalse(last.hasMore());
        assertEquals(first, last.items().getFirst().id());
    }

    @Test
    void repeatedLikeAndFavorite() {
        long user = users.findUsername(admin).id;
        long id = publish(user, "Java");
        for (int i = 0; i < 5; i++) {
            assertEquals(1, interactions.react(id, user, true, true).count());
            assertEquals(1, interactions.react(id, user, false, true).count());
        }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM article_like WHERE article_id=?", Integer.class, id));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM article_favorite WHERE article_id=?", Integer.class, id));
        assertEquals(1, articles.detail(id, null).likeCount());
        assertEquals(1, articles.detail(id, null).favoriteCount());
        for (int i = 0; i < 2; i++) {
            assertEquals(0, interactions.react(id, user, true, false).count());
            assertEquals(0, interactions.react(id, user, false, false).count());
        }
    }
}
