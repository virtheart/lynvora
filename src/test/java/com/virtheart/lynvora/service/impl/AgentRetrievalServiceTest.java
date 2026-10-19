package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 检索词抽取：中文没有分词器，靠词表命中。抽错了要么检索不到岗位，要么把「帮我」这类噪声
 * 当成条件去 LIKE，所以边界值得钉住。
 */
class AgentRetrievalServiceTest {

    /** keywords() 不碰数据库与配置，两个依赖给 null 即可 */
    private final AgentRetrievalService service = new AgentRetrievalService(null, null);

    @Test
    @DisplayName("角色词 + 城市都能抽出来")
    void extractsRoleAndCity() {
        List<String> keywords = service.keywords("帮我看下杭州的 Java 后端岗位");

        assertThat(keywords).contains("java", "后端", "杭州");
    }

    @Test
    @DisplayName("只有城市没有岗位条件：城市被丢弃，避免把结果筛空")
    void cityOnlyIsDropped() {
        assertThat(service.keywords("北京有什么好机会")).isEmpty();
    }

    @Test
    @DisplayName("最多 4 个词，避免 LIKE 条件堆成一片")
    void capsAtFourKeywords() {
        List<String> keywords = service.keywords("前端 后端 算法 测试 运维");

        assertThat(keywords).hasSize(4);
        assertThat(keywords).containsExactly("前端", "后端", "算法", "测试");
    }

    @Test
    @DisplayName("空输入返回空列表，不抛异常")
    void blankInputReturnsEmpty() {
        assertThat(service.keywords(null)).isEmpty();
        assertThat(service.keywords("   ")).isEmpty();
    }

    @Test
    @DisplayName("英文技术词按小写归一")
    void lowercasesEnglishTokens() {
        assertThat(service.keywords("想找 Python 开发")).contains("python");
    }

    @Test
    @DisplayName("城市与岗位词同时出现时，城市排在岗位词之后")
    void cityComesLast() {
        List<String> keywords = service.keywords("深圳 数据分析");

        assertThat(keywords).containsExactly("数据分析", "深圳");
    }
}
