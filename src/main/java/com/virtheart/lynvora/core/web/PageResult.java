package com.virtheart.lynvora.core.web;

import com.baomidou.mybatisplus.core.metadata.IPage;
import java.util.List;

/**
 * 分页出参。后台三个列表页统一吃这一份形状（current/size/total/pages/records），
 * 前端 {@code PageResult} 与它一一对应。
 *
 * @param current 当前页，从 1 开始
 * @param size    每页条数
 * @param total   总条数
 * @param pages   总页数
 * @param records 本页数据
 */
public record PageResult<T>(long current, long size, long total, long pages, List<T> records) {

    public static <T> PageResult<T> of(IPage<?> page, List<T> records) {
        return new PageResult<>(page.getCurrent(), page.getSize(), page.getTotal(), page.getPages(), records);
    }
}
