package com.myzone.dto;

import jakarta.validation.constraints.Size;

public record ShareVerifyRequest(
        @Size(max = 16, message = "提取码过长") String code) {
}
