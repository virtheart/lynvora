package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 「空壳响应」排查用的日志脱敏：结构要留着（要看有哪些字段），凭据不能落日志。
 */
class AlipayLoginServiceImplTest {

    @Test
    @DisplayName("空响应体：标记 (empty)，别打出 null")
    void emptyBody() {
        assertThat(AlipayLoginServiceImpl.maskTokenBody(null)).isEqualTo("(empty)");
        assertThat(AlipayLoginServiceImpl.maskTokenBody("")).isEqualTo("(empty)");
        assertThat(AlipayLoginServiceImpl.maskTokenBody("   ")).isEqualTo("(empty)");
    }

    @Test
    @DisplayName("token 类字段打码，响应结构原样保留")
    void masksTokenFields() {
        String body = "{\"alipay_system_oauth_token_response\":{\"user_id\":\"2088102150477652\","
            + "\"access_token\":\"20120823ac6ffdsdf\",\"expires_in\":\"3600\"},\"sign\":\"abc\"}";
        String masked = AlipayLoginServiceImpl.maskTokenBody(body);

        assertThat(masked).doesNotContain("2088102150477652");
        assertThat(masked).doesNotContain("20120823ac6ffdsdf");
        // 结构在：字段名、非敏感值、签名都在
        assertThat(masked).contains("\"alipay_system_oauth_token_response\"");
        assertThat(masked).contains("\"expires_in\":\"3600\"");
        assertThat(masked).contains("\"sign\":\"abc\"");
    }

    @Test
    @DisplayName("超长响应体截断到 500 字符")
    void truncatesLongBody() {
        String body = "{\"pad\":\"" + "x".repeat(2000) + "\"}";
        String masked = AlipayLoginServiceImpl.maskTokenBody(body);
        assertThat(masked).hasSize(501);
        assertThat(masked).endsWith("…");
    }
}
