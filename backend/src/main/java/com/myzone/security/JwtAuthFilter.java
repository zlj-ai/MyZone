package com.myzone.security;

import com.myzone.mapper.UserMapper;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * JWT 认证过滤器:优先从 Authorization: Bearer 读取;
 * 对媒体流端点(raw/thumb/download/zip)额外允许 ?token= 查询参数,供 <video>/<img>/<a> 标签直接引用。
 * 每请求核对用户状态与令牌版本号,禁用/改密/登出后旧令牌立即失效。
 */
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Pattern MEDIA_PATH =
            Pattern.compile("^/api/files/(zip|\\d+/(raw|thumb|download|transcode-raw))$");

    private final JwtService jwtService;
    private final UserMapper userMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String token = request.getHeader("Authorization");
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        } else {
            token = null;
        }
        if (token == null && "GET".equalsIgnoreCase(request.getMethod())
                && MEDIA_PATH.matcher(request.getRequestURI()).matches()) {
            token = request.getParameter("token");
        }
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                Claims claims = jwtService.parse(token, JwtService.TYPE_ACCESS);
                long userId = Long.parseLong(claims.getSubject());
                String role = claims.get("role", String.class);
                Integer tokenVersion = claims.get("ver", Integer.class);
                // 每请求校验用户状态与令牌版本:禁用/改密/登出后旧令牌立即失效
                com.myzone.entity.User user = userMapper.selectById(userId);
                boolean valid = user != null
                        && user.getStatus() != null && user.getStatus() == 1
                        && user.getTokenVersion() != null && user.getTokenVersion().equals(tokenVersion);
                if (valid) {
                    SecurityUser principal = new SecurityUser(userId, claims.get("username", String.class), role);
                    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                            principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            } catch (Exception ignored) {
                // 无效令牌按未认证处理,由安全规则决定放行或拒绝
            }
        }
        chain.doFilter(request, response);
    }
}
