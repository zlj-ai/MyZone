package com.myzone.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record ShareCreateRequest(
        @NotNull(message = "文件不能为空") Long fileId,
        String extractCode,
        /** 有效天数,0 表示永久 */
        @PositiveOrZero(message = "有效期不合法") Integer expireDays) {
}
