package com.weave.message.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.weave.message.im.model.dto.ConversationMemberParam;
import com.weave.message.im.model.entity.ConversationMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ConversationMemberMapper extends BaseMapper<ConversationMember> {

    @Update("UPDATE im_conversation_member SET unread_count = unread_count + 1 "
            + "WHERE conversation_id = #{conversationId} AND user_id = #{userId}")
    void incrementUnreadCount(ConversationMemberParam param);

    @Update("UPDATE im_conversation_member SET unread_count = 0 "
            + "WHERE conversation_id = #{conversationId} AND user_id = #{userId}")
    void resetUnreadCount(ConversationMemberParam param);

    default void addConversationMember(ConversationMemberParam param) {
        ConversationMember member = ConversationMember.builder()
                .conversationId(param.getConversationId())
                .userId(param.getUserId())
                .build();
        this.insert(member);
    }
}