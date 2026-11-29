package com.myzone.security;

import com.myzone.common.ApiException;
import com.myzone.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * JWT 签发与校验:登录令牌(typ=access)与分享访问令牌(typ=share)共用签名密钥,用 typ 区分。
 */
@Component
public class JwtService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_SHARE = "share";

    private final AppProperties properties;
    private final SecretKey key;

    public JwtService(AppProperties properties) {
        this.properties = properties;
        byte[] bytes = properties.getJwt().getSecret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new ApiException(500, "MYZONE_JWT_SECRET 长度至少 32 字符");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
    }

    public String createAccessToken(long userId, String username, String role, int tokenVersion) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("typ", TYPE_ACCESS);
        claims.put("uid", userId);
        claims.put("username", username);
        claims.put("role", role);
        claims.put("ver", tokenVersion);
        Date now = new Date();
        Date expiry = new Date(now.getTime() + properties.getJwt().getExpireDays() * 86_400_000L);
        return Jwts.builder()
                .claims(claims)
                .subject(String.valueOf(userId))
                .issuedAt(now)
                .expiration(expiry)
                .signWith(key)
                .compact();
    }

    /** 分享访问令牌:有效期短,subject = shareId。 */
    public String createShareToken(long shareId, long shareOwnerUserId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("typ", TYPE_SHARE);
        claims.put("owner", shareOwnerUserId);
        Date now = new Date();
        Date expiry = new Date(now.getTime() + properties.getJwt().getShareTokenHours() * 3_600_000L);
        return Jwts.builder()
                .claims(claims)
                .subject(String.valueOf(shareId))
                .issuedAt(now)
                .expiration(expiry)
                .signWith(key)
                .compact();
    }

    /** 校验并返回 claims,失败抛 ApiException(401)。 */
    public Claims parse(String token, String expectedType) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            if (!expectedType.equals(claims.get("typ", String.class))) {
                throw new ApiException(401, "令牌类型不正确");
            }
            return claims;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(401, "登录状态无效或已过期");
        }
    }
}
