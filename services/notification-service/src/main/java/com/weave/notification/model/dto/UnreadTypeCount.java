package com.weave.notification.model.dto;

import lombok.Data;

/**
 * 按通知类型统计的未读数行，对应 {@code countUnreadByType} 的查询结果。
 */
@Data
public class UnreadTypeCount {
    /** 通知类型 */
    private String type;

    /** 该类型的未读条数 */
    private Long cnt;
}
