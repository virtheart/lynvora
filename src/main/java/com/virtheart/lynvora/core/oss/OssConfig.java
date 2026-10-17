package com.virtheart.lynvora.core.oss;

import com.virtheart.lynvora.core.config.OSSProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 对象存储装配。
 *
 * <p>源模块用 {@code AutoConfiguration.imports} + 自研 {@code Condition} 在 local/oss 之间二选一，
 * 那是可复用 starter 的机械；本应用只有一个实现，交给 {@code @Configuration} 直接装配。
 */
@Configuration
public class OssConfig {

    @Bean
    FileTemplate fileTemplate(OSSProperties properties) {
        return new OssTemplate(properties);
    }
}
