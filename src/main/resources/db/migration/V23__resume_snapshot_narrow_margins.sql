-- 已有简历沿用创建时的模板快照；同步收窄当前稿与历史版本，避免同一模板新旧简历页边距不一致。
UPDATE `vh_resume`
SET `template_snapshot` = JSON_SET(`template_snapshot`,
        '$.config.page.marginTop', 10,
        '$.config.page.marginBottom', 10,
        '$.config.page.marginLeft', 10,
        '$.config.page.marginRight', 10);

UPDATE `vh_resume_version`
SET `template_snapshot` = JSON_SET(`template_snapshot`,
        '$.config.page.marginTop', 10,
        '$.config.page.marginBottom', 10,
        '$.config.page.marginLeft', 10,
        '$.config.page.marginRight', 10);
