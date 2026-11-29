package com.project.razorpay.merchant_service.service.impl;

import com.project.razorpay.common_lib.exception.BusinessRuleViolationException;
import com.project.razorpay.common_lib.exception.DuplicateResourceException;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.common_lib.util.RandomizerUtil;
import com.project.razorpay.merchant_service.dto.request.UpdateWebhookConfigRequest;
import com.project.razorpay.merchant_service.dto.response.WebhookConfigResponse;
import com.project.razorpay.merchant_service.entity.Merchant;
import com.project.razorpay.merchant_service.entity.MerchantWebhookConfig;
import com.project.razorpay.merchant_service.mapper.WebhookConfigMapper;
import com.project.razorpay.merchant_service.repository.MerchantRepository;
import com.project.razorpay.merchant_service.repository.WebhookConfigRepository;
import com.project.razorpay.merchant_service.service.WebhookConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.security.crypto.encrypt.BytesEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class WebhookConfigServiceImpl implements WebhookConfigService {

    private final MerchantRepository merchantRepository;
    private final WebhookConfigRepository merchantWebhookConfigRepository;
    private final BytesEncryptor bytesEncryptor;
    private final WebhookConfigMapper webhookConfigMapper;

    @Override
    public WebhookConfigResponse create(UUID merchantId, UpdateWebhookConfigRequest request) {
        Merchant merchant = merchantRepository.findById(merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Merchant", merchantId));

        String rawSecret = RandomizerUtil.randomBase64(32);
        byte[] rawSecretBytes = rawSecret.getBytes(StandardCharsets.UTF_8);

        String encryptedSecret = Base64.getEncoder().encodeToString
                (bytesEncryptor.encrypt(rawSecretBytes));

        MerchantWebhookConfig config = MerchantWebhookConfig.builder()
                .merchant(merchant)
                .targetUrl(request.targetUrl())
                .checkoutReturnUrl(request.checkoutReturnUrl())
                .enabled(true)
                .eventTypes(request.eventTypes())
                .webhookSecret(encryptedSecret)
                .build();

        config = merchantWebhookConfigRepository.save(config);

        return webhookConfigMapper.toResponse(config, rawSecret);
    }

    @Override
    public List<WebhookConfigResponse> list(UUID merchantId) {
        return merchantWebhookConfigRepository
                .findByMerchant_Id(merchantId).stream()
                .map(config -> webhookConfigMapper.toResponse(config, null))
                .toList();
    }

    @Override
    public String getCheckoutReturnUrl(UUID merchantId) {
        // Two distinct URLs are enough to detect an ambiguous destination.
        List<String> urls = merchantWebhookConfigRepository.findCheckoutReturnUrls(merchantId, Limit.of(2));
        if (urls.isEmpty()) {
            throw new ResourceNotFoundException("CHECKOUT_RETURN_URL", merchantId);
        }
        if (urls.size() > 1) {
            throw new DuplicateResourceException("CHECKOUT_RETURN_URL_CONFLICT",
                    "Active webhook configs must use the same checkout return URL.");
        }

        String url = urls.getFirst();
        if (!isBrowserReturnUrl(url)) {
            throw new BusinessRuleViolationException("INVALID_CHECKOUT_RETURN_URL",
                    "Checkout return URL must be an absolute HTTP(S) URL without credentials.");
        }
        return url;
    }

    private static boolean isBrowserReturnUrl(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getRawUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Override
    public WebhookConfigResponse getById(UUID merchantId, UUID configId) {
        MerchantWebhookConfig config = requireOwnedConfig(merchantId, configId);
        return webhookConfigMapper.toResponse(config, null);
    }

    @Override
    @Transactional
    public WebhookConfigResponse update(UUID merchantId, UUID configId, UpdateWebhookConfigRequest request) {
        MerchantWebhookConfig config = requireOwnedConfig(merchantId, configId);
        config.setTargetUrl(request.targetUrl());
        config.setEventTypes(request.eventTypes());
        log.info("Merchant webhook config updated id={} merchantId={}", configId, merchantId);
        return webhookConfigMapper.toResponse(config, null);
    }

    @Override
    @Transactional
    public void delete(UUID merchantId, UUID configId) {
        MerchantWebhookConfig config = requireOwnedConfig(merchantId, configId);
        merchantWebhookConfigRepository.delete(config);
        log.info("Merchant webhook config deleted id={} merchantId={}", configId, merchantId);
    }

    private MerchantWebhookConfig requireOwnedConfig(UUID merchantId, UUID configId) {
        return merchantWebhookConfigRepository.findByIdAndMerchant_Id(configId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("MerchantWebhookConfig", configId));
    }
}
