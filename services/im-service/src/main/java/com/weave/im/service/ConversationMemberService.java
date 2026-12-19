package com.weave.im.service;

import com.weave.im.model.dto.ConversationMemberParam;

public interface ConversationMemberService {

    // 增加未读数
    void incrementUnreadCount(ConversationMemberParam param);

    // 获取最后阅读的消息id
    Long getLastReadMessageId(ConversationMemberParam param);

    // 更新用户最后阅读消息id
    void updateUserLastReadMessageId(ConversationMemberParam param, Long messageId);

    // 重置未读数
    void resetUnreadCount(ConversationMemberParam param);

    // 上报已读到某条消息：更新已读位置 + 清零未读
    void markRead(Long userId, Long conversationId, Long messageId);
}
