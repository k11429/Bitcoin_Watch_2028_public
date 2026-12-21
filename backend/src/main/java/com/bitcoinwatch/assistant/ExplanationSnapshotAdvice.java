package com.bitcoinwatch.assistant;

import com.bitcoinwatch.security.AppUserPrincipal;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Captures the actual returned analysis, not a later re-query or a client-provided copy. */
@RestControllerAdvice
public class ExplanationSnapshotAdvice implements ResponseBodyAdvice<Object> {
    public static final String HEADER = "X-Explanation-Context";
    private final AssistantStore store;
    private final ExplanationContextFactory factory;
    public ExplanationSnapshotAdvice(AssistantStore store, ExplanationContextFactory factory) { this.store = store; this.factory = factory; }
    @Override public boolean supports(MethodParameter type, Class<? extends HttpMessageConverter<?>> converter) {
        return type.getContainingClass().getPackageName().startsWith("com.bitcoinwatch");
    }
    @Override public Object beforeBodyWrite(Object body, MethodParameter type, MediaType media,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AppUserPrincipal principal)) return body;
        try {
            var context = factory.from(body);
            if (context != null) {
                var id = store.capture(principal.getId(), context);
                if (id != null) response.getHeaders().set(HEADER, id);
                response.getHeaders().setCacheControl("no-store");
            }
        } catch (RuntimeException unavailable) {
            // Explanatory metadata must never break a working market endpoint. No payload logging.
        }
        return body;
    }
}
