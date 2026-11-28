package com.myzone.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

public record InstantUploadRequest(
        @NotBlank(message = "文件名不能为空") String name,
        @NotNull(message = "文件大小不能为空")
        @PositiveOrZero(message = "文件大小不合法") Long size,
        Long parentId,
        @NotBlank(message = "sha256 不能为空")
        @Pattern(regexp = "^[a-fA-F0-9]{64}$", message = "sha256 格式不正确") String sha256) {
}
