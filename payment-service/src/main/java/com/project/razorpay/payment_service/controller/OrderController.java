package com.project.razorpay.payment_service.controller;

import com.project.razorpay.common_lib.context.MerchantContext;
import com.project.razorpay.payment_service.dto.request.CreateOrderRequest;
import com.project.razorpay.payment_service.dto.response.CheckoutCodeResponse;
import com.project.razorpay.payment_service.dto.response.CheckoutOrderResponse;
import com.project.razorpay.payment_service.dto.response.OrderResponse;
import com.project.razorpay.payment_service.service.CheckoutCodeService;
import com.project.razorpay.payment_service.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.project.razorpay.common_lib.web.MerchantRequestGuard.withMerchantId;

@RestController
@RequestMapping("/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final MerchantContext merchantContext;
    private final CheckoutCodeService checkoutCodeService;

    @PostMapping
    public ResponseEntity<OrderResponse> create(@RequestBody @Valid CreateOrderRequest request) {
        return withMerchantId(merchantContext, merchantId -> ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(orderService.create(merchantId, request)));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<CheckoutOrderResponse> getCheckoutOrder(@PathVariable UUID orderId) {
        return withMerchantId(merchantContext, merchantId -> {
            OrderResponse order = orderService.getById(merchantId, orderId);
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(new CheckoutOrderResponse(order.id(), order.receipt(), order.amount(),
                            order.status(), order.expiresAt()));
        });
    }

    @PostMapping("/{orderId}/checkout-code")
    public ResponseEntity<CheckoutCodeResponse> issueCheckoutCode(@PathVariable UUID orderId) {
        return withMerchantId(merchantContext, merchantId -> ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(new CheckoutCodeResponse(checkoutCodeService.issue(merchantId, orderId))));
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<OrderResponse> cancel(@PathVariable UUID orderId) {
        return withMerchantId(merchantContext,
                merchantId -> ResponseEntity.ok(orderService.cancel(merchantId, orderId)));
    }
}
