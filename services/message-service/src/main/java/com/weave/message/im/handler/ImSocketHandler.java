package com.weave.message.im.handler;

import com.corundumstudio.socketio.AckRequest;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.annotation.OnEvent;
import com.weave.message.im.model.dto.ConversationMemberParam;
import com.weave.message.im.model.dto.MessageReadDTO;
import com.weave.message.im.model.dto.PushMessageDto;
import com.weave.message.im.model.dto.SendMessageDTO;
import com.weave.message.im.model.entity.Message;
import com.weave.message.im.service.ConversationMemberService;
import com.weave.message.im.service.MessageService;
import com.weave.message.push.PushEvent;
import com.weave.model.model.dto.PushTaskDto;
import com.weave.model.util.AfterCommit;
import com.weave.rabbitmq.util.MQUtil;
import com.weave.redis.constant.CacheKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 私信域的 Socket 事件处理：发送消息、上报已读。
 * <p>
 * 连接生命周期与推送已拆到 {@code push} 包，这里只处理"私信业务"。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class ImSocketHandler {

    private final MessageService messageService;
    private final ConversationMemberService conversationMemberService;
    private final MQUtil mqUtil;

    /**
     * 处理客户端通过 WebSocket 发送的消息
     */
    @OnEvent(PushEvent.MESSAGE_SEND)
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheKey.CONVERSATION, key = "#dto.fromId + ':' + #dto.toId"),
            @CacheEvict(value = CacheKey.CONVERSATION, key = "#dto.toId + ':' + #dto.fromId")
    })
    public void onSendMessage(SocketIOClient client, SendMessageDTO dto, AckRequest ackRequest) {
        Long fromId = client.get(PushEvent.USER_ID);
        Long toId = dto.getToId();
        String content = dto.getContent();
        log.info("接收到消息: fromId={}, toId={}", fromId, toId);

        Message message = messageService.saveMessage(fromId, toId, content);
        // 先落库再回执，提交后才广播，避免"推了但查不到"
        ackRequest.sendAckData();
        // 推送载荷沿用 {toId, message} 结构，前端私信部分不需要改解析
        AfterCommit.run(() -> mqUtil.push(PushTaskDto.builder()
                .userId(toId)
                .event(PushEvent.MESSAGE_PUSH)
                .payload(PushMessageDto.builder().toId(toId).message(message).build())
                .build()));
    }

    /**
     * 处理客户端上报的已读位置
     */
    @OnEvent(PushEvent.MESSAGE_READ)
    @Transactional(rollbackFor = Exception.class)
    public void onMessageRead(SocketIOClient client, MessageReadDTO dto) {
        Long userId = client.get(PushEvent.USER_ID);
        // 没有有效位置却清零未读会丢未读，直接忽略
        if (dto.getMessageId() == null) {
            log.warn("已读上报缺少 messageId，已忽略: userId={}, conversationId={}", userId, dto.getConversationId());
            return;
        }
        ConversationMemberParam param = ConversationMemberParam.builder()
                .conversationId(dto.getConversationId())
                .userId(userId)
                .build();
        // 已读位置只前进，回退由 mapper 的 SQL 条件兜住
        conversationMemberService.updateUserLastReadMessageId(param, dto.getMessageId());
        // 上报即表示已读到该会话最新一条，未读数清零
        conversationMemberService.resetUnreadCount(param);
        log.debug("更新已读位置: userId={}, conversationId={}, messageId={}",
                userId, dto.getConversationId(), dto.getMessageId());
    }
}