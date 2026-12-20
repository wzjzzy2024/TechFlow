package com.techflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techflow.module.auth.AuthService;
import com.techflow.module.campaign.CampaignService;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

// Explicitly run with -Dtest=K6Fixtures in an isolated benchmark database.
@SpringBootTest
class K6Fixtures {
    @Autowired AuthService auth;
    @Autowired CampaignService campaigns;
    @Autowired ObjectMapper json;

    @Test
    void prepareClaim() throws Exception {
        Path dir = Path.of("../.m1-local");
        Files.createDirectories(dir);
        var accounts = new ArrayList<String>();
        for (int i=0; i<200; i++) {
            String name = "vu" + UUID.randomUUID().toString().substring(0,16);
            String password = UUID.randomUUID().toString();
            auth.register(new AuthService.Register(name,name+"@example.com",password,name));
            accounts.add(auth.login(new AuthService.Login(name,password)).accessToken());
        }
        var start = Instant.now().minusSeconds(30);
        var campaign = campaigns.create(new CampaignService.Create("k6 200 VU","Lua + MQ",20,start,start.plusSeconds(3600)));
        Files.writeString(dir.resolve("accounts.json"),json.writeValueAsString(accounts));
        Files.writeString(dir.resolve("campaign.txt"),Long.toString(campaign.id()));
        System.out.println("k6 accounts=" + accounts.size() + " campaign=" + campaign.id());
    }
}
