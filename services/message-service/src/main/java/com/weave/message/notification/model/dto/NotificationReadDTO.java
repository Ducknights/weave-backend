package com.weave.message.notification.model.dto;

import lombok.Data;

import java.util.List;

/**
 * 标记已读请求。
 * <p>
 * 三种用法：
 * 1) 传 ids：把指定几条标为已读（点开某条通知）；
 * 2) 传 type：把某一类全部标为已读（点开"赞"标签页）；
 * 3) 都不传：不做任何事（清空全部请用 /read-all，避免误操作）。
 */
@Data
public class NotificationReadDTO {

    /** 指定的通知ID列表 */
    private List<Long> ids;

    /** 按类型整体标记：LIKE/COMMENT/FOLLOW... */
    private String type;
}