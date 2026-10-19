package com.virtheart.lynvora;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 配置回归护栏。
 *
 * <p>这里替换掉原来的 {@code @SpringBootTest contextLoads}：那个测试没有任何断言，却隐式要求
 * 一个可连的 MySQL——它曾经能通过，靠的正是 application.yaml 里「指向公网库 + 弱口令」的默认值，
 * 等于用一个必挂的测试反过来锁住了要修的问题。
 *
 * <p>现在改成读配置文本做静态断言：数据库与缓存的连接信息不允许出现默认值。
 * 一旦有人为了「本地省事」把 {@code ${MYSQL_HOST:...}} 写回去，这里当场红。
 */
class ApplicationConfigTest {

    private static final Path CONFIG = Path.of("src/main/resources/application.yaml");

    private static String configText() throws IOException {
        return Files.readString(CONFIG, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("数据源与 Redis 的连接信息不允许有默认值")
    void connectionSettingsHaveNoDefaults() throws IOException {
        String yaml = configText();

        assertThat(yaml)
            .as("数据库主机/账号/密码与 Redis 主机必须由环境变量提供")
            .doesNotContain("${MYSQL_HOST:")
            .doesNotContain("${MYSQL_USER:")
            .doesNotContain("${MYSQL_PASSWORD:")
            .doesNotContain("${REDIS_HOST:");
    }

    @Test
    @DisplayName("端口与库名这类非敏感项仍允许有默认值")
    void nonSensitiveSettingsMayKeepDefaults() throws IOException {
        String yaml = configText();

        assertThat(yaml)
            .contains("${MYSQL_PORT:3306}")
            .contains("${MYSQL_DB:lynvora}")
            .contains("${REDIS_PORT:6379}");
    }

    @Test
    @DisplayName("仓库里不允许出现明文密钥")
    void noPlaintextSecrets() throws IOException {
        String yaml = configText();

        assertThat(yaml)
            .as("application.yaml 不应包含任何真实密钥，secret 一律留空走后台配置")
            .doesNotContain("smtp_password:")
            .doesNotContain("api_key: sk-");
    }
}
