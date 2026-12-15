package com.weave.message.im.service.impl;

import com.weave.message.im.model.dto.ConversationMemberParam;
import com.weave.message.im.service.ConversationMemberService;
import com.weave.model.model.dto.CursorPageDto;
import lombok.RequiredArgsConstructor;
import com.weave.message.im.mapper.MessageMapper;
import com.weave.message.im.model.entity.Message;
import com.weave.message.im.model.enums.MessageType;
import com.weave.message.im.service.ConversationService;
import com.weave.message.im.service.MessageService;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    private final ConversationService conversationService;
    private final ConversationMemberService conversationMemberService;
    private final MessageMapper messageMapper;

    @Override
    public Message saveMessage(Long fromId, Long toId, String content) {
        // 获取或创建私聊会话
        Long conversationId = conversationService.getOrCreatePrivateConversation(fromId, toId);

        // 创建消息
        Message message = Message.builder()
                .conversationId(conversationId)
                .fromUserId(fromId)
                .toUserId(toId)
                .content(content)
                .type(MessageType.TEXT)
                .createTime(LocalDateTime.now())
                .build();
        messageMapper.insert(message);

        // 更新会话内容
        conversationService.updateConversation(fromId, conversationId, message.getContent());

        // 更新发送者已读消息ID
        conversationMemberService.updateUserLastReadMessageId(
                ConversationMemberParam.builder()
                        .conversationId(conversationId)
                        .userId(fromId)
                        .build(),
                message.getId());

        // 增加接收者未读消息计数
        conversationMemberService.incrementUnreadCount(
                ConversationMemberParam.builder()
                        .conversationId(conversationId)
                        .userId(toId)
                        .build());

        return message;
    }

    @Override
    public CursorPageDto<Message, String> getMessages(Long userId, Long conversationId, Long cursorId, int limit) {
        // 处理 cursorId 为空的情况
        if (cursorId == null) cursorId = Long.MAX_VALUE;
        // 限制每页最大条数为20条，防止OOM
        int size = Math.min(limit, 20);
        // 获取消息列表
        List<Message> messages = messageMapper.selectLastN(userId, conversationId, cursorId, size + 1);
        // 构造分页结果,先截断再判断
        boolean hasNext = messages.size() > size;
        // 截断列表
        messages = hasNext ? messages.subList(0, size) : messages;
        // 获取下一页的cursorId
        Long nextCursorId = hasNext ? messages.get(messages.size() - 1).getId() : null;
        return CursorPageDto.<Message,String>builder()
                .items(messages)
                // 末页要返回 null，而不是字符串 "null"（前端按 falsy 判断是否还有下一页）
                .nextCursorId(nextCursorId == null ? null : String.valueOf(nextCursorId))
                .hasNext(hasNext)
                .build();
    }
}
