package com.virtheart.lynvora.core.security;

import lombok.Getter;

/**
 * 内置角色清单：角色码、中文名与用途说明的唯一来源。
 *
 * <p>{@code /init} 按它种角色、{@code @SaCheckRole} 按它比对、角色管理按它拒绝删除——
 * 这三处各写一份字面量就会出现"改了种子清单但校验还认旧的"。
 */
@Getter
public enum BuiltInRole {

    /** 平台管理接口的准入角色，由 /init 建在第一个账号上 */
    ADMIN(BuiltInRole.ADMIN_CODE, "超级管理员", "可访问用户管理与后续平台管理接口"),

    /** 微信扫码进来的普通用户；一期没有自助注册，这个码由后台给用户补挂 */
    USER(BuiltInRole.USER_CODE, "普通用户", "求职进展、投递记录与 AI 会话的归属主体");

    /**
     * 可访问用户管理与后续平台管理接口。
     *
     * <p>{@code @SaCheckRole} 的注解值必须是编译期常量，拿不到 {@code ADMIN.getCode()}，
     * 所以角色码以常量形式留在这里，让控制器注解和枚举共用同一份字面量。
     */
    public static final String ADMIN_CODE = "admin";

    /** 普通用户角色码 */
    public static final String USER_CODE = "user";

    /** 落库与 Sa-Token 校验使用的标识 */
    private final String code;

    /** 界面展示的中文名 */
    private final String name;

    /** 初始化写进 remark 的说明 */
    private final String remark;

    BuiltInRole(String code, String name, String remark) {
        this.code = code;
        this.name = name;
        this.remark = remark;
    }

    /**
     * 判断一个角色标识是否属于内置角色。
     *
     * @param code 待判别的角色码，允许为 null
     */
    public static boolean isBuiltIn(String code) {
        for (BuiltInRole role : values()) {
            if (role.code.equals(code)) {
                return true;
            }
        }
        return false;
    }
}
