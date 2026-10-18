package com.virtheart.lynvora.entity.dto;

/**
 * 修改自动续订开关。只对已开通的会员有意义；没开通过传 true 会在下次开通时生效。
 */
public record AutoRenewDTO(boolean enabled) {
}
