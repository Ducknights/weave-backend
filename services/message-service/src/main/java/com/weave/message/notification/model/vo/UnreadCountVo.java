package com.weave.message.notification.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 未读数：总数 + 按类型分组。
 * <p>
 * 一次返回两项，前端一个接口就能把红点和分类角标都画出来，
 * 不用为每种类型各发一次请求。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UnreadCountVo {

    /** 未读总数 */
    @Builder.Default
    private long total = 0L;

    /** 按通知类型分组的未读数，如 {LIKE: 12, COMMENT: 3} */
    @Builder.Default
    private Map<String, Long> byType = new LinkedHashMap<>();
}