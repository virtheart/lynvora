-- 检索步骤与引用来源此前只走 SSE，刷新历史就丢；这里给消息表补两列，随消息一起落库。
ALTER TABLE `vh_agent_message`
    ADD COLUMN `steps_payload`   mediumtext COMMENT '检索步骤（JSON 数组），历史回看时还原思考链' AFTER `ui_payload`,
    ADD COLUMN `sources_payload` mediumtext COMMENT '引用来源（JSON 数组），历史回看时还原来源面板' AFTER `steps_payload`;
