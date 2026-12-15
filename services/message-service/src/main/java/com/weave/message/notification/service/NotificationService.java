package com.weave.message.notification.service;

import com.weave.message.notification.model.dto.NotificationPushDto;
import com.weave.message.notification.model.vo.NotificationVo;
import com.weave.message.notification.model.vo.UnreadCountVo;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.NotificationMessageDto;

import java.util.List;

public interface NotificationService {

    /**
     * 创建（或聚合更新）一条通知，并返回可直接广播的推送载荷。
     * <p>
     * 返回值可能为 null：自己给自己的互动会被忽略（例如给自己的帖子点赞）。
     */
    NotificationPushDto create(NotificationMessageDto message);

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