package com.techflow.module.campaign;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.campaign.CampaignMapper.Campaign;
import com.techflow.module.user.UserService;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.boot.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class CampaignService implements ApplicationRunner {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final CampaignMapper mapper;
    private final CampaignLuaService lua;
    private final ApplicationEventPublisher events;

    public CampaignService(CampaignMapper mapper, CampaignLuaService lua, ApplicationEventPublisher events) {
        this.mapper = mapper;
        this.lua = lua;
        this.events = events;
    }

    public record Create(@NotBlank @Size(max=128) String title, @Size(max=512) String description,
                         @NotNull @Positive Integer totalQuota, @NotNull Instant startTime, @NotNull Instant endTime) {}
    public record View(long id, String title, String description, int totalQuota, int remainingQuota,
                       Instant startTime, Instant endTime, int status) {}
    public record Claim(long campaignId, String claimStatus, String tip) {}
    public record Receipt(long campaignId, String title, String claimCode, int status, Instant createdAt) {}
    public record Reserved(long id, long user, String requestId) {}

    @Override
    public void run(ApplicationArguments args) {
        for (Campaign campaign : mapper.list()) {
            if (status(campaign) != 2) lua.warm(campaign);
        }
    }

    public View create(Create input) {
        Campaign campaign = new Campaign();
        campaign.title = input.title();
        campaign.description = input.description() == null ? "" : input.description();
        campaign.totalQuota = input.totalQuota();
        campaign.remainingQuota = input.totalQuota();
        campaign.startTime = LocalDateTime.ofInstant(input.startTime(), ZONE).withNano(0);
        campaign.endTime = LocalDateTime.ofInstant(input.endTime(), ZONE).withNano(0);
        if (!campaign.endTime.isAfter(campaign.startTime) || !campaign.endTime.isAfter(LocalDateTime.now(ZONE))) {
            throw new BizException(ErrorCode.INVALID, "结束时间须晚于开始时间和当前时间");
        }
        campaign.status = 1;
        mapper.create(campaign);
        lua.warm(campaign);
        return view(campaign);
    }

    public List<View> list() { return mapper.list().stream().map(this::view).toList(); }
    public View get(long id) { return view(find(id)); }

    public List<Receipt> receipts(long user) {
        return mapper.receipts(user).stream().map(row -> new Receipt(row.campaignId(), row.title(),
            row.claimCode(), row.status(), UserService.utc(row.createdAt()))).toList();
    }

    public Claim claim(long id, long user) {
        Campaign campaign = find(id);
        if (status(campaign) != 1) throw new BizException(ErrorCode.INVALID, "活动未开始或已结束");
        lua.reserve(campaign, user);
        try {
            String requestId = MDC.get("requestId");
            if (requestId == null) requestId = "req_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            events.publishEvent(new Reserved(id, user, requestId));
        } catch (RuntimeException e) {
            lua.release(id, user);
            throw e;
        }
        return new Claim(id, "PROCESSING", "名额已锁定，凭证码将在数秒内发放至您的领取记录与站内信");
    }

    private Campaign find(long id) {
        Campaign campaign = mapper.get(id);
        if (campaign == null) throw new BizException(ErrorCode.NOT_FOUND);
        return campaign;
    }

    private int status(Campaign campaign) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        if (campaign.status == 2 || !now.isBefore(campaign.endTime)) return 2;
        return campaign.status == 0 || now.isBefore(campaign.startTime) ? 0 : 1;
    }

    private View view(Campaign campaign) {
        return new View(campaign.id, campaign.title, campaign.description, campaign.totalQuota,
            lua.remaining(campaign), UserService.utc(campaign.startTime), UserService.utc(campaign.endTime), status(campaign));
    }
}
