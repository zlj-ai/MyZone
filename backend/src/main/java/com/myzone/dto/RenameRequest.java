package com.myzone.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameRequest(
        @NotBlank(message = "名称不能为空")
        @Size(max = 255, message = "名称过长") String name) {
}
