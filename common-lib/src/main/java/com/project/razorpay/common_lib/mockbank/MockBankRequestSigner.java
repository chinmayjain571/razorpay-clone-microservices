package com.project.razorpay.common_lib.mockbank;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

final class MockBankRequestSigner implements ClientHttpRequestInterceptor {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec signingKey;

    MockBankRequestSigner(String secret) {
        signingKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String requestId = UUID.randomUUID().toString();

        // Sign the method, raw path, timestamp and request ID, each followed by LF, then the exact JSON bytes.
        String prefix = request.getMethod().name() + "\n"
                + request.getURI().getRawPath() + "\n" + timestamp + "\n" + requestId + "\n";
        String signature;
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(signingKey);
            mac.update(prefix.getBytes(StandardCharsets.UTF_8));
            signature = HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException ex) {
            throw new IOException("Could not sign Mock Bank request", ex);
        }

        var headers = request.getHeaders();
        headers.set("X-Mock-Bank-Timestamp", timestamp);
        headers.set("X-Mock-Bank-Request-Id", requestId);
        headers.set("X-Mock-Bank-Signature", signature);
        return execution.execute(request, body);
    }
}
