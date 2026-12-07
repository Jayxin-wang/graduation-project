package com.hefengji.auth;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

/** 统一异常响应：业务失败、参数校验、JSON 格式、唯一约束冲突都转换为 {message}。 */
@RestControllerAdvice
public class ApiExceptionHandler {
    // 保留业务明确指定的 HTTP 状态，如 401、409 或 429。
    @ExceptionHandler(ApiException.class)
    ResponseEntity<AuthDtos.MessageResponse> handle(ApiException error) {
        return ResponseEntity.status(error.status).body(new AuthDtos.MessageResponse(error.getMessage()));
    }
    // 对 DTO 校验失败返回第一条提示，前端可直接通过 ElMessage 显示。
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<AuthDtos.MessageResponse> validation(MethodArgumentNotValidException error) {
        String message = error.getBindingResult().getAllErrors().get(0).getDefaultMessage();
        return ResponseEntity.badRequest().body(new AuthDtos.MessageResponse(message));
    }
    // 无效 JSON 或枚举输入不能回显内部解析异常。
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<AuthDtos.MessageResponse> badJson() {
        return ResponseEntity.badRequest().body(new AuthDtos.MessageResponse("请求格式不正确，请检查填写内容"));
    }
    // URL 中的页码、布尔值等类型错误也使用统一提示，不暴露 Java 内部类型。
    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    ResponseEntity<AuthDtos.MessageResponse> badQuery() {
        return ResponseEntity.badRequest().body(new AuthDtos.MessageResponse("查询参数格式不正确"));
    }
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<AuthDtos.MessageResponse> uploadTooLarge() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new AuthDtos.MessageResponse("图片不能超过 5MB，请选择较小的 JPG 或 PNG 图片"));
    }
    @ExceptionHandler(org.springframework.web.multipart.support.MissingServletRequestPartException.class)
    ResponseEntity<AuthDtos.MessageResponse> missingUpload() {
        return ResponseEntity.badRequest().body(new AuthDtos.MessageResponse("请选择需要上传的图片"));
    }
    // 并发注册也可能触发手机号唯一约束，返回友好冲突提示。
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<AuthDtos.MessageResponse> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new AuthDtos.MessageResponse("数据已存在，请刷新后重试"));
    }
}
