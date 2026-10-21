package com.virtheart.lynvora.entity.vo;

/**
 * 简历额度快照。{@code versionLimit} 为 null 表示不限；{@code editable} 是列表项上的单项标记，
 * 因为会员到期后只有最近编辑的一份还能改。
 */
public record ResumeQuotaVO(boolean member, int resumeLimit, long resumeUsed, Integer versionLimit) {
}
