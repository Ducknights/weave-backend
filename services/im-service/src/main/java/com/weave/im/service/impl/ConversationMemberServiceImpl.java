package com.weave.im.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.weave.im.model.dto.ConversationMemberParam;
import com.weave.im.model.entity.ConversationMember;
import com.weave.im.service.ConversationMemberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.im.mapper.ConversationMemberMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Log4j2
@Service
@RequiredArgsConstructor
public class ConversationMemberServiceImpl implements ConversationMemberService {

    private final ConversationMemberMapper conversationMemberMapper;

    @Override
    public void incrementUnreadCount(ConversationMemberParam param) {
        conversationMemberMapper.incrementUnreadCount(param);
    }

    @Override
    public Long getLastReadMessageId(ConversationMemberParam param) {
        // 查询会话成员的已读位置（查询条件在 Service 层构建）
        ConversationMember member = conversationMemberMapper.selectOne(
                new LambdaQueryWrapper<ConversationMember>()
                        .eq(ConversationMember::getUserId, param.getUserId())
                        .eq(ConversationMember::getConversationId, param.getConversationId()));
        return member.getLastReadMessageId();
    }

    @Override
    public void updateUserLastReadMessageId(ConversationMemberParam param, Long messageId) {
        // 更新已读位置（更新条件在 Service 层构建）
        conversationMemberMapper.update(ConversationMember.builder()
                        .conversationId(param.getConversationId())
                        .userId(param.getUserId())
                        .lastReadMessageId(messageId)
                        .build(),
                new LambdaQueryWrapper<ConversationMember>()
                        .eq(ConversationMember::getConversationId, param.getConversationId())
                        .eq(ConversationMember::getUserId, param.getUserId())
                        // 已读位置只前进：客户端可能因乱序或重试上报旧位置，不能让已读回退
                        .and(w -> w.isNull(ConversationMember::getLastReadMessageId)
                                .or()
                                .lt(ConversationMember::getLastReadMessageId, messageId)));
    }

    @Override
    public void resetUnreadCount(ConversationMemberParam param) {
        conversationMemberMapper.resetUnreadCount(param);
    }

    /**
     * 上报已读：已读位置只前进（由 SQL 条件兜住），未读清零。
     * <p>
     * 缺 messageId 时直接忽略：没有有效位置却清零未读会丢未读。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markRead(Long userId, Long conversationId, Long messageId) {
        if (userId == null || conversationId == null || messageId == null) {
            log.warn("已读上报缺少必要参数，已忽略: userId={}, conversationId={}, messageId={}",
                    userId, conversationId, messageId);
            return;
        }
        ConversationMemberParam param = ConversationMemberParam.builder()
                .conversationId(conversationId)
                .userId(userId)
                .build();
        updateUserLastReadMessageId(param, messageId);
        resetUnreadCount(param);
    }
}
