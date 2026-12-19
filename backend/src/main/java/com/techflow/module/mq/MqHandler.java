package com.techflow.module.mq;

import com.techflow.module.campaign.ClaimWriter;
import static com.techflow.config.RabbitConfig.*;
import org.slf4j.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MqHandler {
    private static final Logger log = LoggerFactory.getLogger(MqHandler.class);
    private final MqConsumeLogMapper mapper;
    private final ClaimWriter claims;

    public MqHandler(MqConsumeLogMapper mapper, ClaimWriter claims) {
        this.mapper = mapper;
        this.claims = claims;
    }

    public static String group(String queue) {
        return switch (queue) {
            case CLAIM -> "campaign-claim-consumer";
            case NOTIFY -> "notify-consumer";
            case ES -> "article-es-consumer";
            case REC -> "rec-consumer";
            default -> throw new IllegalArgumentException("Unknown queue");
        };
    }

    @Transactional(rollbackFor=Exception.class)
    public void apply(String queue, MqEvent event) {
        try {
            mapper.record(event.msgId(), group(queue));
        } catch (DuplicateKeyException duplicate) {
            log.info("MQ duplicate skipped queue={} msgId={}", queue, event.msgId());
            return;
        }
        switch (queue) {
            case CLAIM -> claims.persist(event.refId(), event.userId());
            case NOTIFY -> notifyUser(event);
            case REC -> {
                if (event.points() != 0) mapper.score(event.refId(), event.points());
            }
            case ES -> { /* Index updates are completed before this transaction. */ }
            default -> throw new IllegalArgumentException("Unknown queue");
        }
    }

    private void notifyUser(MqEvent event) {
        String type = switch (event.type()) {
            case "article.published" -> "SYSTEM";
            case "interaction.like" -> "LIKE";
            case "interaction.favorite" -> "FAVORITE";
            case "interaction.comment" -> "COMMENT";
            default -> throw new IllegalArgumentException("Unknown notification");
        };
        String title = switch (type) {
            case "LIKE" -> "文章收到点赞";
            case "FAVORITE" -> "文章被收藏";
            case "COMMENT" -> "收到新评论";
            default -> "文章发布成功";
        };
        mapper.notifyUser(event.userId(), type, title, title + "，文章编号 " + event.refId(), event.refId());
    }
}
