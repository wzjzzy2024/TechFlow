package com.techflow.module.campaign;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.campaign.CampaignMapper.Campaign;
import com.techflow.module.user.UserService;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

@Service
public class CampaignLuaService {
    private final StringRedisTemplate redis;
    private final CampaignMapper mapper;
    private final DefaultRedisScript<Long> claim = new DefaultRedisScript<>();
    private static final DefaultRedisScript<Long> WARM = new DefaultRedisScript<>("""
        if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
        for i=3,#ARGV do redis.call('SADD', KEYS[2], ARGV[i]) end
        redis.call('SET', KEYS[1], ARGV[1], 'EXAT', ARGV[2])
        redis.call('EXPIREAT', KEYS[2], ARGV[2])
        return 1
        """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
        if redis.call('SREM',KEYS[2],ARGV[1]) == 1 and redis.call('EXISTS',KEYS[1]) == 1 then
            return redis.call('INCR',KEYS[1])
        end
        return 0
        """, Long.class);

    public CampaignLuaService(StringRedisTemplate redis, CampaignMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
        claim.setLocation(new ClassPathResource("lua/claim_quota.lua"));
        claim.setResultType(Long.class);
    }

    private List<String> keys(long id) {
        return List.of("tf:campaign:stock:" + id, "tf:campaign:users:" + id);
    }

    public void warm(Campaign campaign) {
        var args = new ArrayList<String>();
        args.add(Integer.toString(campaign.remainingQuota));
        args.add(Long.toString(UserService.utc(campaign.endTime).plusSeconds(3600).getEpochSecond()));
        for (long user : mapper.users(campaign.id)) args.add(Long.toString(user));
        redis.execute(WARM, keys(campaign.id), args.toArray());
    }

    public int remaining(Campaign campaign) {
        String stock = redis.opsForValue().get(keys(campaign.id).getFirst());
        return stock == null ? campaign.remainingQuota : Integer.parseInt(stock);
    }

    public void reserve(Campaign campaign, long user) {
        var keys = keys(campaign.id);
        if (!redis.hasKey(keys.getFirst())) warm(campaign);
        Long result = redis.execute(claim, keys, Long.toString(user));
        if (Long.valueOf(-1).equals(result)) throw new BizException(ErrorCode.DUPLICATE);
        if (Long.valueOf(0).equals(result)) throw new BizException(ErrorCode.SOLD_OUT);
        if (!Long.valueOf(1).equals(result)) throw new BizException(ErrorCode.INTERNAL);
        try {
            redis.expireAt(keys.getLast(), UserService.utc(campaign.endTime).plusSeconds(3600));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(getClass()).error("Campaign set expiry failed id={}", campaign.id, e);
        }
    }

    public void release(long id, long user) {
        redis.execute(RELEASE, keys(id), Long.toString(user));
    }
}
