package com.weave.notification.service;

import com.weave.notification.model.dto.NotificationPushDto;
import com.weave.notification.model.vo.NotificationVo;
import com.weave.notification.model.vo.UnreadCountVo;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.NotificationMessageDto;

import java.util.List;

public interface NotificationService {

    /**
     * 创建（或聚合更新）一条通知，<b>只负责落库</b>。
     * <p>
     * 返回通知主键；返回 null 表示被忽略（自己给自己的互动、缺少接收者），调用方不必推送。
     */
    Long create(NotificationMessageDto message);

    /**
     * 组装推送载荷（推送侧专用）：按 id 回查通知、渲染文案、带上最新未读数。
     * <p>
     * 通知已被删除（或不存在）时返回 null。
     */
    NotificationPushDto buildPushPayload(Long notificationId);

    /**
     * 通知列表，按 id 倒序游标分页
     *
     * @param type 类型过滤，可为空
     */
    CursorPageDto<NotificationVo, String> list(Long userId, String type, Long cursorId, int limit);

    /**
     * 未读数（总数 + 按类型分组）
     */
    UnreadCountVo unreadCount(Long userId);

    /**
     * 标记已读：优先按 ids，其次按 type；都没有则不做任何事
     */
    void markRead(Long userId, List<Long> ids, String type);

    /**
     * 全部标记已读
     */
    void markAllRead(Long userId);
}