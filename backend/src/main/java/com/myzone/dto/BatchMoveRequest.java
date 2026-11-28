package com.myzone.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record BatchMoveRequest(
        @NotEmpty(message = "请选择要移动的项") List<Long> ids,
        Long targetParentId) {
}
