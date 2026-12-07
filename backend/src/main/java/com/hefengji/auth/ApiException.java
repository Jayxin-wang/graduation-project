package com.hefengji.auth;

import org.springframework.http.HttpStatus;

/** 可预期的业务异常：同时携带 HTTP 状态与中文提示，由统一异常处理器转换为 JSON。 */
public class ApiException extends RuntimeException {
    final HttpStatus status;
    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
}
