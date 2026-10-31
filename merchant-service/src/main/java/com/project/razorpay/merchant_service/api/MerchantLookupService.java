package com.project.razorpay.merchant_service.api;


import com.project.razorpay.common_lib.dto.SettlementBankDetails;
import com.project.razorpay.common_lib.dto.WebhookTarget;

import java.util.List;
import java.util.UUID;

public interface MerchantLookupService {

    List<WebhookTarget> getActiveConfigsForEvent(UUID merchantId, String eventType);

    List<UUID> listActiveMerchantIds();

    SettlementBankDetails getSettlementBankDetailsForUpdate(UUID merchantId);
}
