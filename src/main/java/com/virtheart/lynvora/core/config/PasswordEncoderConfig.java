package com.virtheart.lynvora.core.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 密码散列器。Sa-Token 自带的 BCrypt 已弃用，这里单独引 spring-security-crypto，不引 starter-security，
 * 避免与 Sa-Token 两套过滤器抢登录。
 */
@Configuration
public class PasswordEncoderConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
