package com.myzone.dto;

import java.time.LocalDateTime;

public record UserInfo(
        Long id,
        String username,
        String role,
        Long quotaBytes,
        Long usedBytes,
        Integer status,
        LocalDateTime createdAt) {
}
