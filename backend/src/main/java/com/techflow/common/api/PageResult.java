package com.techflow.common.api;

import com.techflow.common.exception.BizException;
import java.util.List;

public record PageResult<T>(List<T> items, int page, int pageSize, long total, boolean hasMore) {
    public static long offset(int page, int size) {
        if (page < 1 || size < 1 || size > 50) {
            throw new BizException(ErrorCode.INVALID, "page 必须大于 0，pageSize 必须在 1 到 50 之间");
        }
        return (page - 1L) * size;
    }

    public static <T> PageResult<T> of(List<T> items, int page, int size, long total) {
        return new PageResult<>(items, page, size, total, (long) page * size < total);
    }
}
