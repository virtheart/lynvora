package com.virtheart.lynvora.core.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

/**
 * 主键是 19 位雪花，超过 JS 的安全整数（2^53-1），JSON 出参一律转成字符串，
 * 否则浏览器拿到就是被四舍五入过的 ID。入参方向 Spring 自己转回 Long。
 */
@Configuration
public class JacksonConfig {

    @Bean
    JsonMapperBuilderCustomizer longToStringSerializer() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(Long.class, ToStringSerializer.instance);
        module.addSerializer(Long.TYPE, ToStringSerializer.instance);
        return builder -> builder.addModule(module);
    }
}
