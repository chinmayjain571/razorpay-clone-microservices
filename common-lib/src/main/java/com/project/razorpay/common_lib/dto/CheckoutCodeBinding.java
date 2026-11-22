package com.project.razorpay.common_lib.dto;

import java.util.UUID;

public record CheckoutCodeBinding(UUID orderId, UUID merchantId) {}
