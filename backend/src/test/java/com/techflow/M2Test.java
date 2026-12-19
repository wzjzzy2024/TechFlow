package com.techflow;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.article.*;
import com.techflow.module.campaign.CampaignService;
import com.techflow.module.user.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntToLongFunction;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class M2Test {
    @Autowired CampaignService campaigns;
    @Autowired ArticleCacheService cache;
    @SpyBean ArticleService articles;
    @Autowired JdbcTemplate db;
    @Autowired StringRedisTemplate redis;
    @Autowired UserMapper users;
    @Autowired BCryptPasswordEncoder encoder;
    private final List<Long> accounts = new ArrayList<>();
    private final List<Long> fixtures = new ArrayList<>();

    @Test
    void negativeCache() {
        long id = 999999999L;
        String key = "tf:article:detail:" + id;
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE id=?", Integer.class, id));
        redis.delete(key);
        for (int i = 0; i < 2; i++) {
            var error = assertThrows(BizException.class, () -> cache.detail(id, null, "test"));
            assertEquals(ErrorCode.NOT_FOUND, error.error);
        }
        verify(articles, times(1)).snapshot(id);
        long ttl = redis.getExpire(key);
        assertEquals("__NULL__", redis.opsForValue().get(key));
        assertTrue(ttl > 110 && ttl <= 120);
        System.out.printf("negative: codes=40401,40401 MySQL loads=1 value=__NULL__ ttl=%ds%n", ttl);
    }

    @Test
    void l1L2AndPubSub() {
        long id = db.queryForObject("SELECT MIN(id) FROM article WHERE status=1 AND deleted=0", Long.class);
        String key = "tf:article:detail:" + id;
        cache.invalidate(id);
        redis.delete(key);
        var view = cache.detail(id, null, "reader");
        long ttl = redis.getExpire(key);
        assertTrue(ttl >= 1799 && ttl <= 2100);
        assertEquals(view, cache.detail(id, null, "reader"));
        cache.invalidate(id);
        assertEquals(view, cache.detail(id, null, "reader"));
        verify(articles, times(1)).snapshot(id);
        redis.delete(key);
        cache.detail(id, null, "reader");
        verify(articles, times(1)).snapshot(id);
        redis.convertAndSend(ArticleCacheService.CHANNEL, Long.toString(id));
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            cache.detail(id, null, "reader");
            verify(articles, times(2)).snapshot(id);
        });
        assertFalse(redis.hasKey("tf:lock:article:" + id));
        System.out.printf("cache: L1/L2 hit ttl=%ds PubSub invalidation OK%n", ttl);
    }

    @Test
    void twoHundredUsers() throws Exception {
        createUsers(200);
        long id = campaign();
        var results = race(id, 200, accounts::get);
        assertEquals(20, Collections.frequency(results, 0));
        assertEquals(180, Collections.frequency(results, 40903));
        verifyStock(id, 20);
        System.out.println("200 users: success=20 soldOut=180 Redis=0 MySQL=0 claims=20 distinct=20");
    }

    @Test
    void sameUser() throws Exception {
        createUsers(1);
        long id = campaign();
        var results = race(id, 20, index -> accounts.getFirst());
        assertEquals(1, Collections.frequency(results, 0));
        assertEquals(19, Collections.frequency(results, 40902));
        verifyStock(id, 1);
        assertEquals(1, campaigns.receipts(accounts.getFirst()).size());
        System.out.println("same user: success=1 duplicate(40902)=19 Redis=19 MySQL=19 claims=1");
    }

    private long campaign() {
        Instant now = Instant.now();
        var view = campaigns.create(new CampaignService.Create("M2-" + UUID.randomUUID(),
            "验收", 20, now.minusSeconds(60), now.plusSeconds(600)));
        fixtures.add(view.id());
        assertEquals("20", redis.opsForValue().get("tf:campaign:stock:" + view.id()));
        return view.id();
    }

    private List<Integer> race(long id, int count, IntToLongFunction user) throws Exception {
        var ready = new CountDownLatch(count);
        var start = new CountDownLatch(1);
        var outcomes = new ArrayList<Future<Integer>>();
        try (var pool = Executors.newFixedThreadPool(count)) {
            try {
                for (int index = 0; index < count; index++) {
                    long userId = user.applyAsLong(index);
                    outcomes.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        try {
                            assertEquals("PROCESSING", campaigns.claim(id, userId).claimStatus());
                            return 0;
                        } catch (BizException e) {
                            return e.error.code;
                        }
                    }));
                }
                assertTrue(ready.await(15, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            var results = new ArrayList<Integer>();
            for (var future : outcomes) results.add(future.get(30, TimeUnit.SECONDS));
            return results;
        }
    }

    private void verifyStock(long id, int expected) {
        assertEquals(String.valueOf(20 - expected), redis.opsForValue().get("tf:campaign:stock:" + id));
        assertEquals(expected, redis.opsForSet().size("tf:campaign:users:" + id));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertEquals(expected, db.queryForObject("SELECT COUNT(*) FROM campaign_claim WHERE campaign_id=?", Integer.class, id));
            assertEquals(expected, db.queryForObject("SELECT COUNT(DISTINCT user_id) FROM campaign_claim WHERE campaign_id=?", Integer.class, id));
            assertEquals(20 - expected, db.queryForObject("SELECT remaining_quota FROM campaign WHERE id=?", Integer.class, id));
            assertEquals(expected, db.queryForObject("SELECT version FROM campaign WHERE id=?", Integer.class, id));
            assertEquals(expected, db.queryForObject("SELECT COUNT(*) FROM notification WHERE type='CAMPAIGN' AND ref_id=?", Integer.class, id));
        });
    }

    private void createUsers(int count) {
        String hash = encoder.encode(UUID.randomUUID().toString());
        for (int i = 0; i < count; i++) {
            SysUser user = new SysUser();
            user.username = UUID.randomUUID().toString().replace("-", "");
            user.nickname = "M2测试";
            user.email = user.username + "@example.invalid";
            user.passwordHash = hash;
            users.insert(user);
            accounts.add(user.id);
        }
    }

    @AfterEach
    void cleanup() {
        for (long id : fixtures) {
            db.update("DELETE FROM notification WHERE type='CAMPAIGN' AND ref_id=?", id);
            db.update("DELETE FROM campaign_claim WHERE campaign_id=?", id);
            db.update("DELETE FROM campaign WHERE id=?", id);
            redis.delete(List.of("tf:campaign:stock:" + id, "tf:campaign:users:" + id));
        }
        for (long id : accounts) db.update("DELETE FROM sys_user WHERE id=?", id);
    }
}
