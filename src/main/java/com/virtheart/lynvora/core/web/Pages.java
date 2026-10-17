package com.virtheart.lynvora.core.web;

/** 分页入参的兜底：页码最小 1，每页 1-100 条，别让一个 pageSize=100000 的请求把库拖死 */
public final class Pages {

    private static final long DEFAULT_SIZE = 20;
    private static final long MAX_SIZE = 100;

    private Pages() {
    }

    public static long pageNum(long value) {
        return value < 1 ? 1 : value;
    }

    public static long pageSize(long value) {
        if (value < 1) {
            return DEFAULT_SIZE;
        }
        return Math.min(value, MAX_SIZE);
    }
}
