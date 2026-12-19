package com.weave.im.service.impl;

import com.weave.im.model.dto.ConversationMemberParam;
import com.weave.im.model.dto.PushMessageDto;
import com.weave.rabbitmq.push.PushGateway;
import com.weave.im.service.ConversationMemberService;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.constant.PushEvent;
import com.weave.redis.constant.CacheKey;
import lombok.RequiredArgsConstructor;
import com.weave.im.mapper.MessageMapper;
import com.weave.im.model.entity.Message;
import com.weave.im.model.enums.MessageType;
import com.weave.im.service.ConversationService;
import com.weave.im.service.MessageService;
import lombok.extern.log4j.Log4j2;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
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
    private final PushGateway pushGateway;

    /**
     * 发送消息：落库 + 推送。
     * <p>
     * v2 起客户端改走 HTTP 上行，这个方法就是原 {@code ImSocketHandler#onSendMessage} 的落点：
     * 落库与推送仍在同一事务语义内 —— 推送由 {@link PushGateway} 延迟到提交之后执行，
     * 避免"推了但查不到"。
     */
    @Override
    @Caching(evict = {
            @CacheEvict(value = CacheKey.CONVERSATION, key = "#fromId + ':' + #toId"),
            @CacheEvict(value = CacheKey.CONVERSATION, key = "#toId + ':' + #fromId")
    })
    public Message sendAndPush(Long fromId, Long toId, String content) {
        Message message = saveMessage(fromId, toId, content);
        // 推送载荷沿用 {toId, message} 结构，前端私信部分不需要改解析
        pushGateway.push(toId, PushEvent.MESSAGE_PUSH,
                PushMessageDto.builder().toId(toId).message(message).build());
        return message;
    }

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
