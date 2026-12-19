package com.techflow.module.campaign;

import com.techflow.module.campaign.CampaignService.Reserved;
import org.slf4j.*;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class ClaimListener {
    private static final Logger log = LoggerFactory.getLogger(ClaimListener.class);
    private final ClaimWriter writer;
    private final CampaignMapper mapper;
    private final CampaignLuaService lua;

    public ClaimListener(ClaimWriter writer, CampaignMapper mapper, CampaignLuaService lua) {
        this.writer = writer;
        this.mapper = mapper;
        this.lua = lua;
    }

    @Async
    @EventListener
    public void consume(Reserved event) {
        try (var ignored = MDC.putCloseable("requestId", event.requestId())) {
            for (int attempt = 0; attempt <= 3; attempt++) {
                try {
                    writer.persist(event.id(), event.user());
                    return;
                } catch (RuntimeException e) {
                    log.error("Claim write failed campaign={} user={} attempt={}", event.id(), event.user(), attempt, e);
                }
            }
            try {
                if (!mapper.claimed(event.id(), event.user())) lua.release(event.id(), event.user());
            } catch (RuntimeException e) {
                log.error("Claim reconciliation required campaign={} user={}", event.id(), event.user(), e);
            }
        }
    }
}
