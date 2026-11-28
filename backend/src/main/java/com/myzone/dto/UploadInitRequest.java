package com.myzone.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record UploadInitRequest(
        @NotBlank(message = "文件名不能为空") String name,
        @NotNull(message = "文件大小不能为空")
        @PositiveOrZero(message = "文件大小不合法") Long size,
        Long parentId) {
}
