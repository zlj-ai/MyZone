package com.myzone.security;

import com.myzone.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 进程内固定窗口限流器(家庭规模部署,无需 Redis):
 * 防止对注册邀请码、分享提取码、登录密码的在线爆破。
 */
@Component
public class RateLimiter {

    private static final long WINDOW_MS = 60_000;
    private static final int LIMIT_REGISTER = 5;       // 注册尝试:次/分钟/IP
    private static final int LIMIT_LOGIN = 10;         // 登录尝试:次/分钟/IP
    private static final int LIMIT_SHARE_VERIFY = 10;  // 提取码校验:次/分钟/分享/IP

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public void checkRegister(HttpServletRequest request) {
        check("reg:" + clientIp(request), LIMIT_REGISTER);
    }

    public void checkLogin(HttpServletRequest request) {
        check("login:" + clientIp(request), LIMIT_LOGIN);
    }

    public void checkShareVerify(String token, HttpServletRequest request) {
        check("share:" + token + ":" + clientIp(request), LIMIT_SHARE_VERIFY);
    }

    private void check(String key, int limit) {
        long now = System.currentTimeMillis();
        Window window = windows.compute(key, (k, old) ->
                old == null || now - old.start >= WINDOW_MS ? new Window(now) : old);
        if (window.count.incrementAndGet() > limit) {
            throw new ApiException(429, "尝试过于频繁,请 1 分钟后再试");
        }
        if (windows.size() > 10_000) {
            windows.entrySet().removeIf(e -> now - e.getValue().start >= WINDOW_MS);
        }
    }

    /** 反代(nginx 已传 X-Real-IP)优先,否则取直连地址。 */
    public static String clientIp(HttpServletRequest request) {
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) {
            return real.trim();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static final class Window {
        private final long start;
        private final AtomicInteger count = new AtomicInteger();

        private Window(long start) {
            this.start = start;
        }
    }
}
