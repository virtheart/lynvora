package com.virtheart.lynvora.entity.vo;

/**
 * 文件出参。
 *
 * <p>{@code url} 是可直接渲染的带签名链接（桶私有，1 天有效），前端拿到就能用，不需要再调一次文件接口；
 * 要一条新的就重取本接口或重取业务对象。故意不给过期时间：一旦给出，客户端就会自己写续期逻辑，
 * "这条 URL 不是持久数据"就变成两份真相。
 *
 * @param id 文件编号。19 位雪花，出参由全局 Jackson 统一转成字符串
 */
public record FileVO(Long id, String scene, String original, String type, Long fileSize, String url) {
}
