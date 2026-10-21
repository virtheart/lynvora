-- 简历域：模板、简历草稿、不可变版本；投递增加简历版本快照关联。

CREATE TABLE `vh_resume_template` (
  `id` bigint NOT NULL COMMENT 'ID',
  `code` varchar(64) NOT NULL COMMENT '模板编码，创建后不可改',
  `name` varchar(64) NOT NULL COMMENT '模板名称',
  `category_code` varchar(32) NOT NULL COMMENT '分类，指向 vh_dict(type=resume_template_category)',
  `description` varchar(255) DEFAULT NULL COMMENT '适用场景说明',
  `cover_file_id` bigint DEFAULT NULL COMMENT '封面文件ID，可空',
  `config_json` json NOT NULL COMMENT '版式/主题/章节配置（线上版本）',
  `draft_config_json` json DEFAULT NULL COMMENT '未发布草稿配置；发布时覆盖 config_json',
  `tier` varchar(16) NOT NULL DEFAULT 'member' COMMENT 'free / member',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '0草稿 1已发布 2已下架',
  `recommended` tinyint NOT NULL DEFAULT 0 COMMENT '是否推荐',
  `sort` int NOT NULL DEFAULT 0 COMMENT '排序，越小越前',
  `version` int NOT NULL DEFAULT 1 COMMENT '发布版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_resume_template_code` (`code`),
  KEY `idx_resume_template_status` (`status`, `sort`)
) COMMENT='简历模板：配置驱动，不存用户内容';

CREATE TABLE `vh_resume` (
  `id` bigint NOT NULL,
  `user_id` bigint NOT NULL COMMENT '所属用户',
  `title` varchar(80) NOT NULL COMMENT '简历标题',
  `template_id` bigint NOT NULL COMMENT '当前模板ID',
  `template_snapshot` json NOT NULL COMMENT '创建/换模板时的模板完整快照',
  `data_json` json NOT NULL COMMENT '当前草稿内容',
  `presentation_json` json NOT NULL COMMENT '章节顺序与显示',
  `target_position_id` bigint DEFAULT NULL COMMENT '目标岗位ID，可空',
  `target_position_label` varchar(160) DEFAULT NULL COMMENT '公司·岗位快照',
  `revision` int NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  `last_version_no` int NOT NULL DEFAULT 0 COMMENT '最新版本号',
  `draft_dirty` tinyint NOT NULL DEFAULT 0 COMMENT '草稿是否有未版本化修改',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_resume_user_updated` (`user_id`, `deleted`, `update_time`),
  KEY `idx_resume_template` (`template_id`, `deleted`)
) COMMENT='简历：当前草稿与模板快照';

CREATE TABLE `vh_resume_version` (
  `id` bigint NOT NULL,
  `resume_id` bigint NOT NULL COMMENT '所属简历',
  `version_no` int NOT NULL COMMENT '简历内版本号，从1递增',
  `data_json` json NOT NULL COMMENT '版本内容快照',
  `presentation_json` json NOT NULL COMMENT '版本展示设置快照',
  `template_id` bigint NOT NULL COMMENT '当时模板ID',
  `template_snapshot` json NOT NULL COMMENT '当时模板快照',
  `change_type` varchar(16) NOT NULL COMMENT 'create/manual/ai/template/rollback/import',
  `change_summary` varchar(255) DEFAULT NULL COMMENT '一句话变更摘要',
  `source_version_no` int DEFAULT NULL COMMENT '回退来源版本号',
  `source_conversation_id` bigint DEFAULT NULL COMMENT 'AI 写入来源会话ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_resume_version_no` (`resume_id`, `version_no`),
  KEY `idx_resume_version_time` (`resume_id`, `create_time`)
) COMMENT='简历版本：不可变快照，回退也新增';

ALTER TABLE `vh_application`
  ADD COLUMN `resume_id` bigint NULL COMMENT '投递所用简历ID',
  ADD COLUMN `resume_version_id` bigint NULL COMMENT '投递时锁定的简历版本ID',
  ADD COLUMN `resume_title` varchar(80) NULL COMMENT '投递时简历标题快照',
  ADD KEY `idx_application_resume` (`resume_id`);

INSERT IGNORE INTO `vh_dict` (`id`, `type`, `parent_id`, `code`, `name`, `level`, `sort`)
VALUES (2111900000000000001, 'resume_template_category', 0, 'minimal', '极简', 1, 1),
       (2111900000000000002, 'resume_template_category', 0, 'business', '商务', 1, 2),
       (2111900000000000003, 'resume_template_category', 0, 'campus', '校招', 1, 3),
       (2111900000000000004, 'resume_template_category', 0, 'soe', '国企', 1, 4),
       (2111900000000000005, 'resume_template_category', 0, 'tech', '技术', 1, 5),
       (2111900000000000006, 'resume_template_category', 0, 'education', '教育', 1, 6),
       (2111900000000000007, 'resume_template_category', 0, 'medical', '医疗', 1, 7),
       (2111900000000000008, 'resume_template_category', 0, 'finance', '金融', 1, 8),
       (2111900000000000009, 'resume_template_category', 0, 'creative', '创意', 1, 9);

INSERT IGNORE INTO `vh_resume_template`
(`id`, `code`, `name`, `category_code`, `description`, `config_json`, `tier`, `status`, `recommended`, `sort`, `version`)
VALUES
(2111900000000000101, 'minimal-single', '极简单栏', 'minimal', '少装饰、排版优先，通用与技术岗都适用',
 '{"layout":"single","layoutConfig":{},"page":{"marginTop":18,"marginBottom":18,"marginLeft":18,"marginRight":18},"theme":{"accent":"#111827","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#F9FAFB","divider":"#E5E7EB","font":"sans","fontSize":13,"lineHeight":1.6,"density":"standard","sectionTitle":"underline"},"header":{"photo":"right","photoShape":"rounded","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作/实习经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'free', 1, 1, 10, 1),
(2111900000000000102, 'classic-sidebar', '经典双栏', 'business', '左侧信息栏、右侧经历主栏，商务与综合岗通用',
 '{"layout":"sidebar-left","layoutConfig":{"sidebarWidth":32,"sidebarSections":["intent","skills","certificates"]},"page":{"marginTop":14,"marginBottom":14,"marginLeft":16,"marginRight":16},"theme":{"accent":"#1F4E79","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#F3F6FA","divider":"#D9E2EC","font":"sans","fontSize":13,"lineHeight":1.55,"density":"standard","sectionTitle":"bar"},"header":{"photo":"right","photoShape":"circle","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作/实习经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'free', 1, 1, 20, 1),
(2111900000000000103, 'campus-standard', '校招标准', 'campus', '突出教育背景与实习项目，应届校招首选',
 '{"layout":"single","layoutConfig":{},"page":{"marginTop":16,"marginBottom":16,"marginLeft":16,"marginRight":16},"theme":{"accent":"#2563EB","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#EFF6FF","divider":"#DBEAFE","font":"sans","fontSize":13,"lineHeight":1.6,"density":"standard","sectionTitle":"bar"},"header":{"photo":"right","photoShape":"rounded","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"实习经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'free', 1, 1, 30, 1),
(2111900000000000104, 'tech-sidebar', '技术研发', 'tech', '右侧技能栏、紧凑行距，适合研发与算法岗',
 '{"layout":"sidebar-right","layoutConfig":{"sidebarWidth":30,"sidebarSections":["skills","certificates","awards"]},"page":{"marginTop":14,"marginBottom":14,"marginLeft":15,"marginRight":15},"theme":{"accent":"#0F766E","text":"#1F2937","muted":"#64748B","background":"#FFFFFF","panel":"#F0FDFA","divider":"#CCFBF1","font":"sans","fontSize":12,"lineHeight":1.5,"density":"compact","sectionTitle":"plain"},"header":{"photo":"right","photoShape":"rounded","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作/实习经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"技术栈","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'member', 1, 1, 40, 1),
(2111900000000000105, 'soe-band', '国企正式', 'soe', '顶部色带页头、衬线正文，国企与事业单位风格',
 '{"layout":"header-band","layoutConfig":{},"page":{"marginTop":14,"marginBottom":14,"marginLeft":17,"marginRight":17},"theme":{"accent":"#7F1D1D","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#FEF2F2","divider":"#E5E7EB","font":"serif","fontSize":13,"lineHeight":1.6,"density":"standard","sectionTitle":"underline"},"header":{"photo":"right","photoShape":"square","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'member', 1, 0, 50, 1),
(2111900000000000106, 'edu-clean', '教育师范', 'education', '衬线标题、宽行距，教师与教育行业适用',
 '{"layout":"single","layoutConfig":{},"page":{"marginTop":16,"marginBottom":16,"marginLeft":17,"marginRight":17},"theme":{"accent":"#B45309","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#FFFBEB","divider":"#FDE68A","font":"serif","fontSize":13,"lineHeight":1.65,"density":"standard","sectionTitle":"bar"},"header":{"photo":"right","photoShape":"rounded","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"教学与实践经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'member', 1, 0, 60, 1),
(2111900000000000107, 'medical-sidebar', '医疗护理', 'medical', '左侧证书与技能栏，突出执业资质',
 '{"layout":"sidebar-left","layoutConfig":{"sidebarWidth":30,"sidebarSections":["intent","certificates","skills"]},"page":{"marginTop":14,"marginBottom":14,"marginLeft":15,"marginRight":15},"theme":{"accent":"#0369A1","text":"#1F2937","muted":"#64748B","background":"#FFFFFF","panel":"#F0F9FF","divider":"#E0F2FE","font":"sans","fontSize":13,"lineHeight":1.55,"density":"compact","sectionTitle":"bar"},"header":{"photo":"right","photoShape":"circle","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作/实习经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"执业证书","visible":true}]}',
 'member', 1, 0, 70, 1),
(2111900000000000108, 'finance-classic', '金融财务', 'finance', '衬线正文、下划线章节，银行与财务岗适用',
 '{"layout":"single","layoutConfig":{},"page":{"marginTop":15,"marginBottom":15,"marginLeft":17,"marginRight":17},"theme":{"accent":"#1E3A8A","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#F8FAFC","divider":"#CBD5E1","font":"serif","fontSize":13,"lineHeight":1.55,"density":"standard","sectionTitle":"underline"},"header":{"photo":"right","photoShape":"square","contactLayout":"inline"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作/实习经历","visible":true},{"key":"projects","title":"项目经历","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'member', 1, 0, 80, 1),
(2111900000000000109, 'academic-single', '学术科研', 'campus', '紧凑单栏、无照片，适合科研与深造申请',
 '{"layout":"single","layoutConfig":{},"page":{"marginTop":16,"marginBottom":16,"marginLeft":18,"marginRight":18},"theme":{"accent":"#374151","text":"#111827","muted":"#6B7280","background":"#FFFFFF","panel":"#F9FAFB","divider":"#E5E7EB","font":"serif","fontSize":12,"lineHeight":1.5,"density":"compact","sectionTitle":"plain"},"header":{"photo":"none","photoShape":"rounded","contactLayout":"inline"},"sections":[{"key":"intent","title":"研究兴趣","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"科研与工作经历","visible":true},{"key":"projects","title":"科研项目","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'member', 1, 0, 90, 1),
(2111900000000000110, 'creative-band', '创意设计', 'creative', '顶部色带 + 左侧头像，视觉与内容并重',
 '{"layout":"header-band","layoutConfig":{},"page":{"marginTop":14,"marginBottom":14,"marginLeft":16,"marginRight":16},"theme":{"accent":"#C2410C","text":"#1F2937","muted":"#6B7280","background":"#FFFFFF","panel":"#FFF7ED","divider":"#FED7AA","font":"sans","fontSize":13,"lineHeight":1.6,"density":"relaxed","sectionTitle":"pill"},"header":{"photo":"left","photoShape":"circle","contactLayout":"stacked"},"sections":[{"key":"intent","title":"求职意向","visible":true},{"key":"summary","title":"个人简介","visible":true},{"key":"educations","title":"教育背景","visible":true},{"key":"experiences","title":"工作经历","visible":true},{"key":"projects","title":"代表项目","visible":true},{"key":"skills","title":"专业技能","visible":true},{"key":"awards","title":"荣誉奖项","visible":true},{"key":"certificates","title":"证书","visible":true}]}',
 'member', 1, 1, 100, 1);

UPDATE `vh_plan`
SET `features` = CONCAT(`features`, '\n简历最多 20 份、版本不限、全部模板', '\n简历 AI 生成与改写')
WHERE `code` = 'annual_all'
  AND `features` NOT LIKE '%简历最多 20 份%';
