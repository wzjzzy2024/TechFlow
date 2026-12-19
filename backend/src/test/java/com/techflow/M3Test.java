package com.techflow;

import com.techflow.module.campaign.*;
import com.techflow.module.mq.*;
import com.techflow.module.search.SearchService;
import com.techflow.module.user.UserMapper;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class M3Test {
    @Autowired CampaignService campaigns;
    @Autowired CampaignMapper mapper;
    @Autowired CampaignLuaService lua;
    @Autowired MqProducer producer;
    @Autowired JdbcTemplate db;
    @Autowired UserMapper users;
    @Autowired StringRedisTemplate redis;
    @Autowired SearchService search;
    @Value("${techflow.init-admin.username}") String admin;
    @Value("${techflow.search.engine}") String engine;

    @Test
    void twoDeliveriesOneCommit(CapturedOutput output) {
        long user = users.findUsername(admin).id;
        Instant now = Instant.now();
        long id = campaigns.create(new CampaignService.Create("M3-" + UUID.randomUUID(), "幂等测试", 2,
            now.minusSeconds(60), now.plusSeconds(600))).id();
        var event = MqEvent.create("campaign.claim", id, user, 0);
        try {
            lua.reserve(mapper.get(id), user);
            producer.publish(event);
            producer.publish(event);
            await().atMost(Duration.ofSeconds(15)).until(() ->
                output.getAll().contains("MQ duplicate skipped queue=tf.queue.campaign.claim msgId=" + event.msgId()));
            int logs = db.queryForObject("SELECT COUNT(*) FROM mq_consume_log WHERE msg_id=? AND consumer_group='campaign-claim-consumer'",
                Integer.class, event.msgId());
            int notices = db.queryForObject("SELECT COUNT(*) FROM notification WHERE ref_id=? AND user_id=? AND type='CAMPAIGN'",
                Integer.class, id, user);
            int version = db.queryForObject("SELECT version FROM campaign WHERE id=?", Integer.class, id);
            int remaining = mapper.get(id).remainingQuota;
            int claims = mapper.users(id).size();
            System.out.printf("msgId=%s deliveries=2 logs=%d notices=%d claims=%d version=%d remaining=%d%n",
                event.msgId(), logs, notices, claims, version, remaining);
            assertEquals(1, logs);
            assertEquals(1, notices);
            assertEquals(1, claims);
            assertEquals(1, version);
            assertEquals(1, remaining);
        } finally {
            db.update("DELETE FROM notification WHERE type='CAMPAIGN' AND ref_id=?", id);
            db.update("DELETE FROM campaign_claim WHERE campaign_id=?", id);
            db.update("DELETE FROM campaign WHERE id=?", id);
            db.update("DELETE FROM mq_consume_log WHERE msg_id=?", event.msgId());
            redis.delete(List.of("tf:campaign:stock:" + id, "tf:campaign:users:" + id));
        }
    }

    @Test
    void redisSearch() {
        var results = search.search("Redis", null, null, "relevance", 1, 10);
        assertEquals(engine.equals("es") ? "elasticsearch" : "mysql", results.engine());
        assertFalse(results.items().isEmpty());
        assertTrue(results.items().stream().anyMatch(item -> item.titleHighlight().contains("<em>Redis</em>")));
        System.out.printf("search engine=%s total=%d title=%s%n", results.engine(), results.total(),
            results.items().getFirst().titleHighlight());
    }
}
