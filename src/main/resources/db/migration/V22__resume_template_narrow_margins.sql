-- 已发布模板与未发布草稿统一收窄到 10mm 页边距；默认值与校验下限同为此值。
UPDATE `vh_resume_template`
SET `config_json` = JSON_SET(`config_json`,
        '$.page.marginTop', 10,
        '$.page.marginBottom', 10,
        '$.page.marginLeft', 10,
        '$.page.marginRight', 10),
    `draft_config_json` = CASE
        WHEN `draft_config_json` IS NULL THEN NULL
        ELSE JSON_SET(`draft_config_json`,
            '$.page.marginTop', 10,
            '$.page.marginBottom', 10,
            '$.page.marginLeft', 10,
            '$.page.marginRight', 10)
    END;
