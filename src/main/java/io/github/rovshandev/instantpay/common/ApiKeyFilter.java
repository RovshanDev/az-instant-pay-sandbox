package io.github.rovshandev.instantpay.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/**
 * Every call to {@code /api/v1/**} needs a known {@code X-Api-Key}. The client id is put on the request,
 * so idempotency keys of different clients never collide.
 *
 * <p>A real instant payment system uses mutual TLS and signed messages between banks; an API key is enough for a sandbox.
 */
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

    public static final String CLIENT_ATTRIBUTE = "sandbox.clientId";

    private final SandboxProperties properties;

    public ApiKeyFilter(SandboxProperties properties) {
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader("X-Api-Key");
        String clientId = key == null ? null : properties.clients().stream()
                .filter(client -> constantTimeEquals(client.apiKey(), key))
                .map(SandboxProperties.Client::id)
                .findFirst()
                .orElse(null);
        if (clientId == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("{\"status\":401,\"title\":\"Unauthorized\",\"detail\":\"Missing or unknown X-Api-Key\"}");
            return;
        }
        request.setAttribute(CLIENT_ATTRIBUTE, clientId);
        chain.doFilter(request, response);
    }

    /** Compares in constant time, so the response time does not reveal how many characters were right. */
    private static boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }
}
