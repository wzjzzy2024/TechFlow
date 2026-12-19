package com.techflow.module.campaign;

import com.techflow.common.annotation.RateLimit;
import com.techflow.common.api.Result;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.campaign.CampaignService.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CampaignController {
    private final CampaignService campaigns;

    public CampaignController(CampaignService campaigns) { this.campaigns = campaigns; }

    @GetMapping("/campaigns")
    public Result<List<View>> list() { return Result.ok(campaigns.list()); }

    @GetMapping("/campaigns/{id}")
    public Result<View> get(@PathVariable long id) { return Result.ok(campaigns.get(id)); }

    @PostMapping("/admin/campaigns")
    public Result<View> create(@Valid @RequestBody Create input) { return Result.ok(campaigns.create(input)); }

    @PostMapping("/campaigns/{id}/claim")
    @RateLimit(key="user", limit=3, windowSeconds=1)
    public Result<Claim> claim(@PathVariable long id) {
        return Result.ok(campaigns.claim(id, SecurityUtils.current().id()));
    }

    @GetMapping("/campaigns/my-claims")
    public Result<List<Receipt>> receipts() {
        return Result.ok(campaigns.receipts(SecurityUtils.current().id()));
    }
}
