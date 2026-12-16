package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtheart.lynvora.entity.vo.ResumeVO;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 简历写入结果卡：没有目标岗位的简历也要能出卡。 */
class AgentResumeCardBuilderTest {

    private static ResumeVO resume(String targetPositionLabel) {
        return new ResumeVO(1L, "全栈开发工程师-社招版", 1L, "单栏", null, targetPositionLabel,
            3, 2, false, true, Map.of(), Map.of(), Map.of(), null, null, null, null);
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
    @DisplayName("目标岗位为空时照常出卡，/target 写 null")
    void buildsCardWithoutTargetPosition() {
        List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
            "s1", "简历已更新", resume(null), "已改好");

        assertThat(dataOf(commands, "/target")).isNull();
        assertThat(dataOf(commands, "/name")).isEqualTo("全栈开发工程师-社招版");
    }
}
