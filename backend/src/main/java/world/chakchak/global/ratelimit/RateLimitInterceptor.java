package world.chakchak.global.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;
import world.chakchak.global.security.LoginUser;

@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter rateLimiter;

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RateLimit rule = method.getMethodAnnotation(RateLimit.class);
        if (rule == null) {
            return true;
        }

        String key = buildBucketKey(method, rule, request);
        long retryAfterSeconds = rateLimiter.tryConsume(key, rule);
        if (retryAfterSeconds > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
            throw new BusinessException(CommonErrorCode.TOO_MANY_REQUESTS);
        }
        return true;
    }

    private String buildBucketKey(
            HandlerMethod method, RateLimit rule, HttpServletRequest request) {
        return method.getBeanType().getSimpleName()
                + "."
                + method.getMethod().getName()
                + ":"
                + resolveSubject(rule.key(), request);
    }

    // prod는 forward-headers-strategy: native 설정으로 프록시 뒤에서도 getRemoteAddr()가 실제 클라이언트 IP다.
    private String resolveSubject(RateLimitKey key, HttpServletRequest request) {
        if (key == RateLimitKey.USER) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof LoginUser user) {
                return "user-" + user.userId();
            }
        }
        return "ip-" + request.getRemoteAddr();
    }
}
