package com.project.razorpay.merchant_service.repository;

import com.project.razorpay.merchant_service.entity.MerchantWebhookConfig;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookConfigRepository extends JpaRepository<MerchantWebhookConfig, Integer> {

    List<MerchantWebhookConfig> findByMerchant_Id(UUID merchantId);

    Optional<MerchantWebhookConfig> findByIdAndMerchant_Id(UUID configId, UUID merchantId);

    List<MerchantWebhookConfig> findByMerchant_IdAndEnabledTrue(UUID merchantId);

    @Query("""
            select distinct trim(config.checkoutReturnUrl)
            from MerchantWebhookConfig config
            where config.merchant.id = :merchantId
              and config.enabled = true
              and trim(config.checkoutReturnUrl) <> ''
            """)
    List<String> findCheckoutReturnUrls(UUID merchantId, Limit limit);
}
