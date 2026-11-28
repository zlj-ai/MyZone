package com.myzone.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record BatchRequest(@NotEmpty(message = "请选择要操作的项") List<Long> ids) {
}
