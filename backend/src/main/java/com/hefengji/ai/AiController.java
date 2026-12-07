package com.hefengji.ai;

import jakarta.servlet.http.HttpServletRequest;
import com.hefengji.auth.AuthDtos;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 小禾苗聊天入口：匿名可问，接口自身按 IP 限流，不能执行商城写操作。 */
@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final DeepSeekService service;

    public AiController(DeepSeekService service) {
        this.service = service;
    }

    @PostMapping("/chat")
    public AiDtos.ChatResponse chat(@Valid @RequestBody AiDtos.ChatRequest request, HttpServletRequest http,
                                    @AuthenticationPrincipal AuthDtos.UserView user) {
        return service.chat(request, http.getRemoteAddr(), user);
    }
}
