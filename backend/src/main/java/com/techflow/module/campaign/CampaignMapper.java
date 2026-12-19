package com.techflow.module.campaign;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CampaignMapper {
    class Campaign {
        public Long id;
        public String title;
        public String description;
        public int totalQuota;
        public int remainingQuota;
        public LocalDateTime startTime;
        public LocalDateTime endTime;
        public int status;
    }

    @Select("SELECT * FROM campaign WHERE id=#{id}")
    Campaign get(long id);

    @Select("SELECT * FROM campaign ORDER BY start_time DESC,id DESC")
    List<Campaign> list();

    @Insert("""
        INSERT INTO campaign(title,description,total_quota,remaining_quota,start_time,end_time,status)
        VALUES(#{title},#{description},#{totalQuota},#{totalQuota},#{startTime},#{endTime},1)
        """)
    @Options(useGeneratedKeys=true,keyProperty="id")
    int create(Campaign campaign);

    @Select("SELECT user_id FROM campaign_claim WHERE campaign_id=#{id}")
    List<Long> users(long id);

    @Select("SELECT EXISTS(SELECT 1 FROM campaign_claim WHERE campaign_id=#{id} AND user_id=#{user})")
    boolean claimed(long id, long user);

    @Update("""
        UPDATE campaign SET remaining_quota=remaining_quota-1, version=version+1
        WHERE id=#{id} AND remaining_quota>0
        """)
    int decrement(long id);

    @Insert("INSERT INTO campaign_claim(campaign_id,user_id,claim_code) VALUES(#{id},#{user},#{code})")
    int claim(long id, long user, String code);

    @Insert("""
        INSERT INTO notification(user_id,type,title,content,ref_id)
        VALUES(#{user},'CAMPAIGN','活动领取成功',#{content},#{id})
        """)
    int notifyUser(long id, long user, String content);

    record Receipt(long campaignId, String title, String claimCode, int status, LocalDateTime createdAt) {}

    @Select("""
        SELECT c.id,c.title,r.claim_code,r.status,r.created_at FROM campaign_claim r
        JOIN campaign c ON c.id=r.campaign_id WHERE r.user_id=#{user} ORDER BY r.id DESC
        """)
    List<Receipt> receipts(long user);
}
