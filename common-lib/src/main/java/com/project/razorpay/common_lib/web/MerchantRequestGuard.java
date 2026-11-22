package com.project.razorpay.common_lib.web;

import com.project.razorpay.common_lib.context.MerchantContext;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.UUID;
import java.util.function.Function;

public final class MerchantRequestGuard {

    private MerchantRequestGuard() {
    }

    public static <T> ResponseEntity<T> withMerchantId(
            MerchantContext merchantContext,
            Function<UUID, ResponseEntity<T>> action
    ) {
        UUID merchantId = merchantContext.getMerchantId();
        if (merchantId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore()).build();
        }

        return action.apply(merchantId);
    }
}
