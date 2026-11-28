package com.myzone.common;

import lombok.Getter;

/**
 * 业务异常,携带给前端展示的消息与错误码。
 */
@Getter
public class ApiException extends RuntimeException {

    private final int code;

    public ApiException(String message) {
        this(400, message);
    }

    public ApiException(int code, String message) {
        super(message);
        this.code = code;
    }
}
