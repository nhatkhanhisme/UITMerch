package com.uitmerch.backend.campaign.repository;
import com.uitmerch.backend.campaign.entity.Campaign;
import com.uitmerch.backend.campaign.entity.CampaignVariant;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface CampaignVariantRepository extends JpaRepository<CampaignVariant,UUID> {
    List<CampaignVariant> findByCampaignIdOrderById(UUID campaignId);
    Optional<CampaignVariant> findByCampaignIdAndMerchId(UUID campaignId,UUID merchId);
    @Query("select c.id from Campaign c, CampaignVariant v where v.campaignId=c.id and v.merchId=:merch and c.state=com.uitmerch.backend.campaign.entity.Campaign$State.ACTIVE")
    List<UUID> activeCampaigns(@Param("merch") UUID merchId);
}
