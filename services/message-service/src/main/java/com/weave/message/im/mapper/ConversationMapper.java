package com.weave.message.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.weave.message.im.model.entity.Conversation;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;

@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {

    // 创建初始会话
    default Long createConversation(Long userA, Long userB){
        Conversation conversation = Conversation.builder()
                .userSmallId(Math.min(userA, userB))
                .userBigId(Math.max(userA, userB))
                .createTime(LocalDateTime.now())
                .build();
        return insert(conversation) > 0 ? conversation.getId() : null;
    }

    /**
     * 更新会话的最后一条消息。
     * <p>
     * 必须同时刷新 {@code last_message_time}：会话列表按它倒序，漏了这一步会让
     * 所有会话时间显示为 null、顺序变成"按主键"（等于"按创建顺序"），
     * 新消息不会把会话顶到最前面。
     */
    default void updateConversation(Long conversationId, String content){
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .lastMessage(content)
                .lastMessageTime(LocalDateTime.now())
                .build();
        updateById(conversation);
    }
}