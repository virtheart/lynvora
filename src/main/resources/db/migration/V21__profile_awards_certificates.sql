ALTER TABLE `vh_user_profile`
    ADD COLUMN `awards` json DEFAULT NULL COMMENT '荣誉奖项 [{name,date,detail}]' AFTER `skills`,
    ADD COLUMN `certificates` json DEFAULT NULL COMMENT '证书 [{name,date,detail}]' AFTER `awards`;
