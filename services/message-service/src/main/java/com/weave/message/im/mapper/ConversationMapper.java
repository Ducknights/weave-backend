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

    // 更新会话内容
    default void updateConversation(Long conversationId, String content){
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .lastMessage(content)
                .build();
        updateById(conversation);
    }
}