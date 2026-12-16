package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 确认卡的按钮契约：动作必须是官方 {@code action.event} 结构。
 *
 * <p>曾经 {@link AgentA2ui#action} 自己又包了一层 {@code action}，前端读
 * {@code action.event.name} 得到空值，点确认毫无反应、请求也发不出去。
 */
class ProfileCardBuilderTest {

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> componentsOf(List<Map<String, Object>> commands) {
        for (Map<String, Object> command : commands) {
            Object body = command.get("updateComponents");
            if (body instanceof Map<?, ?> map && map.get("components") != null) {
                return (List<Map<String, Object>>) map.get("components");
            }
        }
        throw new AssertionError("命令里没有 updateComponents");
    }

    private static Map<String, Object> buttonOf(List<Map<String, Object>> commands, String id) {
        return componentsOf(commands).stream()
            .filter(component -> id.equals(component.get("id")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("卡片里没有按钮 " + id));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> eventOf(Map<String, Object> button) {
        Object action = button.get("action");
        assertThat(action).isInstanceOf(Map.class);
        Map<String, Object> actionMap = (Map<String, Object>) action;
        assertThat(actionMap).containsOnlyKeys("event");
        Object event = actionMap.get("event");
        assertThat(event).isInstanceOf(Map.class);
        return (Map<String, Object>) event;
    }

    @Test
    @DisplayName("确认与取消按钮的事件名、actionId 都直接挂在 action.event 下")
    void buttonsCarryTopLevelEvent() {
        List<Map<String, Object>> commands = ProfileCardBuilder.confirmAction(
            "action-s-1", "s-1",
            new ProfileCardBuilder.ConfirmCopy("确认执行 1 项操作", "批量操作", "确认执行",
                "点「确认执行」后才会真正执行这 1 项操作", false),
            List.of(new ProfileCardBuilder.ConfirmItem("更新个人信息", "补充手机号与邮箱")));

        Map<String, Object> confirmEvent = eventOf(buttonOf(commands, "confirm"));
        assertThat(confirmEvent.get("name")).isEqualTo("confirm_action");
        assertThat(confirmEvent.get("context")).isEqualTo(Map.of("actionId", "s-1"));

        Map<String, Object> cancelEvent = eventOf(buttonOf(commands, "cancel"));
        assertThat(cancelEvent.get("name")).isEqualTo("cancel_action");
        assertThat(cancelEvent.get("context")).isEqualTo(Map.of("actionId", "s-1"));
    }
}
