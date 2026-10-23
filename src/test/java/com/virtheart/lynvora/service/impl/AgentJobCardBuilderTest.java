package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtheart.lynvora.service.impl.AgentRetrievalService.JobHit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 岗位卡的组装：卡上写谁、写几张、标题怎么写，都由模型给的列表与文案决定。
 *
 * <p>这条契约是 chat 页踩过的坑：曾经检索工具每次调用都无条件推一张卡，卡上是命中列表前 N 条，
 * 于是用户问「推荐一个」却刷出三张卡。现在模型挑好岗位后自己调呈现动作，
 * 组装层只照着画，所以这里把「给几个画几个」「标题用模型写的」钉住。
 */
class AgentJobCardBuilderTest {

    private static JobHit job(long id, String title) {
        return new JobHit(id, title, "某集团", "南宁", "本科", "2027 届",
            "2026-12-01", "3 年以上", "公告原文", "https://example.com/" + id);
    }

    private static List<Map<String, Object>> componentOf(List<Map<String, Object>> commands) {
        for (Map<String, Object> command : commands) {
            Object body = command.get("updateComponents");
            if (body instanceof Map<?, ?> map && map.get("components") != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> list = (List<Map<String, Object>>) map.get("components");
                return list;
            }
        }
        throw new AssertionError("命令里没有 updateComponents");
    }

    private static Object dataOf(List<Map<String, Object>> commands, String path) {
        for (Map<String, Object> command : commands) {
            Object update = command.get("updateDataModel");
            if (update instanceof Map<?, ?> map && path.equals(map.get("path"))) {
                return map.get("value");
            }
        }
        throw new AssertionError("命令里没有 path=" + path);
    }

    @Test
    @DisplayName("模型给一个就画一个，不补足也不截断")
    void drawsExactlyWhatModelPicked() {
        List<Map<String, Object>> commands = AgentJobCardBuilder.compose(
            List.of(job(1, "控制算法工程师")), "s1", "最匹配的岗位", "岗位方向对得上");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) dataOf(commands, "/jobs");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("label")).isEqualTo("某集团 · 控制算法工程师");
    }

    @Test
    @DisplayName("标题与副标题用模型写的文案")
    void usesModelCopy() {
        List<Map<String, Object>> commands = AgentJobCardBuilder.compose(
            List.of(job(1, "控制算法工程师")), "s1", "最匹配的岗位", "你的算法背景对得上");

        assertThat(componentOf(commands).stream()
            .filter(c -> "Card".equals(c.get("component")))
            .findFirst()
            .orElseThrow()
            .get("title")).isEqualTo("最匹配的岗位");
        assertThat(dataOf(commands, "/summary")).isEqualTo("你的算法背景对得上");
    }

    @Test
    @DisplayName("模型没给标题时兜默认文案，不出现空标题")
    void fallsBackToDefaultCopy() {
        List<Map<String, Object>> commands = AgentJobCardBuilder.compose(
            List.of(job(1, "控制算法工程师")), "s1", "  ", null);

        assertThat(componentOf(commands).stream()
            .filter(c -> "Card".equals(c.get("component")))
            .findFirst()
            .orElseThrow()
            .get("title")).isEqualTo("推荐岗位");
        assertThat(dataOf(commands, "/summary")).isEqualTo("共 1 个 · 点击按钮可继续追问");
    }

    @Test
    @DisplayName("超过上限的岗位不画上去")
    void capsAtMaxCards() {
        List<JobHit> many = java.util.stream.IntStream.rangeClosed(1, 6)
            .mapToObj(i -> job(i, "岗位" + i))
            .toList();

        List<Map<String, Object>> commands = AgentJobCardBuilder.compose(many, "s1", "岗位", null);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) dataOf(commands, "/jobs");
        assertThat(rows).hasSize(AgentJobCardBuilder.MAX_CARDS);
    }
}
