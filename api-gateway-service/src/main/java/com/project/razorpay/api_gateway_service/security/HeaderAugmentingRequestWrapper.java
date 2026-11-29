package com.project.razorpay.api_gateway_service.security;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.springframework.util.LinkedCaseInsensitiveMap;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;

public class HeaderAugmentingRequestWrapper extends HttpServletRequestWrapper {

    private final Map<String, String> extraHeaders = new LinkedCaseInsensitiveMap<>(Locale.ROOT);
    private byte[] cachedBody;

    public HeaderAugmentingRequestWrapper(HttpServletRequest request) {
        super(request);
    }

    @Override
    public String getAuthType() {
        return super.getAuthType();
    }

    public void putHeader(String name, String value) {
        extraHeaders.put(name, value);
    }

    public void removeHeader(String name) {
        extraHeaders.put(name, null);
    }

    public byte[] cacheBody(int maxBytes) throws IOException {
        if (cachedBody == null) {
            // The extra byte lets the caller detect requests exceeding its limit.
            cachedBody = super.getInputStream().readNBytes(maxBytes + 1);
        }
        return cachedBody;
    }

    @Override
    public int getContentLength() {
        return cachedBody == null ? super.getContentLength() : cachedBody.length;
    }

    @Override
    public long getContentLengthLong() {
        return cachedBody == null ? super.getContentLengthLong() : cachedBody.length;
    }

    @Override
    public BufferedReader getReader() throws IOException {
        if (cachedBody == null) {
            return super.getReader();
        }
        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
        if (cachedBody == null) {
            return super.getInputStream();
        }

        var stream = new ByteArrayInputStream(cachedBody);
        return new ServletInputStream() {
            @Override
            public int read() {
                return stream.read();
            }

            @Override
            public int read(byte[] bytes, int offset, int length) {
                return stream.read(bytes, offset, length);
            }

            @Override
            public boolean isFinished() {
                return stream.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                throw new IllegalStateException("Cached requests use synchronous reading");
            }
        };
    }

    @Override
    public String getHeader(String name) {
        return extraHeaders.containsKey(name) ? extraHeaders.get(name) : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        if (!extraHeaders.containsKey(name)) {
            return super.getHeaders(name);
        }
        String value = extraHeaders.get(name);
        return value == null ? Collections.emptyEnumeration() : Collections.enumeration(Collections.singletonList(value));
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        var names = new LinkedHashSet<String>();
        extraHeaders.forEach((name, value) -> {
            if (value != null) {
                names.add(name);
            }
        });
        Collections.list(super.getHeaderNames()).stream()
                .filter(name -> !extraHeaders.containsKey(name))
                .forEach(names::add);
        return Collections.enumeration(names);
    }
}
