package com.weave.notification.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.Map;

/**
 * 未读数：按通知类型分组。
 * <p>
 * 只返回分组结果，总数由调用方求和即可
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UnreadCountVo {

    /** 按通知类型分组的未读数，如 {LIKE: 12, COMMENT: 3} */
    @Builder.Default
    private Map<String, Long> byType = new HashMap<>();
}
