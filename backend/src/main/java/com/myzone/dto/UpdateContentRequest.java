package com.myzone.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateContentRequest(
        @NotNull(message = "内容不能为空")
        @Size(max = 2_000_000, message = "在线编辑仅支持 2MB 以内的文本文件") String content) {
}
