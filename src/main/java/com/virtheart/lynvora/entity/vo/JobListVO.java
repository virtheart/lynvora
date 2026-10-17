package com.virtheart.lynvora.entity.vo;

import java.util.List;

/**
 * 岗位列表出参。
 *
 * <p>三个计数用 int 而不是 long：全局 Jackson 把 Long 一律序列化成字符串（防雪花 ID 丢精度），
 * 计数被转成 "28" 之后前端还得再转回来。int 不在那条规则里，出去就是真数字。
 *
 * @param total     命中筛选条件的总数
 * @param available 其中还能投的条数（截止时间为空或未过期），列表头部的「当前可投递」
 * @param locked    被会员权益挡住、本次没有下发的条数；0 表示全部可见
 */
public record JobListVO(List<JobCardVO> items, int total, int available, int locked) {
}
