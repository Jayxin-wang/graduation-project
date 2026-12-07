package com.hefengji;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 后端启动类：Spring Boot 扫描 com.hefengji 下的控制器、服务和仓储并启动 HTTP 服务。
 * 排除默认用户配置，使用自己的 Cookie 登录；开启定时任务以清理过期登录记录。
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class HeFengJiApplication {
    /** Java 程序入口；端口、数据库和开发配置由 resources 中的 properties 文件提供。 */
    public static void main(String[] args) {
        SpringApplication.run(HeFengJiApplication.class, args);
    }
}
