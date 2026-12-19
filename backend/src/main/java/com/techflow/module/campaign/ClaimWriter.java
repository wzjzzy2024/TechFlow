package com.techflow.module.campaign;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClaimWriter {
    private final CampaignMapper mapper;

    public ClaimWriter(CampaignMapper mapper) { this.mapper = mapper; }

    @Transactional(rollbackFor=Exception.class)
    public void persist(long id, long user) {
        if (mapper.claimed(id, user)) return;
        if (mapper.decrement(id) != 1) throw new BizException(ErrorCode.SOLD_OUT);
        String code = UUID.randomUUID().toString();
        mapper.claim(id, user, code);
        mapper.notifyUser(id, user, "领取成功，凭证码：" + code);
    }
}
