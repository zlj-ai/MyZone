package com.myzone.security;

/**
 * 当前登录用户信息(存于 SecurityContext)。
 */
public record SecurityUser(long id, String username, String role) {

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }
}
