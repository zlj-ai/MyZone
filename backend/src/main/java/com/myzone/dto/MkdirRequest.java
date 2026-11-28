package com.myzone.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MkdirRequest(
        Long parentId,
        @NotBlank(message = "文件夹名不能为空")
        @Size(max = 255, message = "名称过长") String name) {
}
