package com.weave.message.im.handler;

import com.corundumstudio.socketio.AckRequest;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.corundumstudio.socketio.annotation.OnConnect;
import com.corundumstudio.socketio.annotation.OnDisconnect;
import com.corundumstudio.socketio.annotation.OnEvent;
import com.weave.model.util.CacheKeyUtil;
import com.weave.redis.util.RedisUtil;
import com.weave.model.util.JwtUtil;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.rabbitmq.constant.MQueue;
import com.weave.message.im.model.dto.ConversationMemberParam;
import com.weave.message.im.model.dto.MessageReadDTO;
// 原来是同包（com.weave.chat.service）引用，移到 handler 包后必须显式 import
import com.weave.message.im.service.ConversationMemberService;
import com.weave.message.im.service.MessageService;
import com.weave.rabbitmq.util.MQUtil;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.data.redis.connection.RedisKeyCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import com.weave.redis.constant.CacheKey;
import com.weave.message.im.model.dto.SendMessageDTO;
import com.weave.message.im.model.entity.Message;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Log4j2
@Component
@RequiredArgsConstructor
public class ImSocketHandler {

    private final ThreadPoolTaskScheduler taskScheduler;
    private final SocketIOServer socketIOServer;
    private final MessageService messageService;
    private final ConversationMemberService conversationMemberService;
    private final StringRedisTemplate redisTemplate;
    private final RedisUtil redisUtil;
    private final MQUtil mqUtil;
    private final JwtUtil jwtUtil;

    // 用户ID -> SocketIOClient 映射
    private final Map<Long, SocketIOClient> onlineClients = new ConcurrentHashMap<>();

    private final String USER_ID = "userId";
    // 消息发送事件
    private final String MESSAGE_SEND = "message:send";
    // 消息推送事件
    private final String MESSAGE_PUSH = "message:push";
    // 已读消息
    private final String MESSAGE_READ = "message:read";

    @PostConstruct
    public void start() {
        socketIOServer.start();
        log.info("Socket.IO 运行在端口: {}", socketIOServer.getConfiguration().getPort());
    }

    @PreDestroy
    public void stop() {
        socketIOServer.stop();
    }

    /**
     * 客户端连接事件
     */
    @OnConnect
    public void onConnect(SocketIOClient client) {
        Long userId = getUserIdFromToken(client);
        client.set(USER_ID, userId);
        onlineClients.put(userId, client);
        redisUtil.set(CacheKeyUtil.buildCacheKey(CacheKey.USER_ONLINE, userId), "true", Duration.ofSeconds(90),false);
        log.info("用户上线: userId={}, sessionId={}", userId, client.getSessionId());
    }

    /**
     * 客户端断开连接事件
     */
    @OnDisconnect
    public void onDisconnect(SocketIOClient client) {
        Long userId = client.get(USER_ID);
        // 仅当断开的连接与当前在线连接一致时才清理，防止误删新连接
        onlineClients.remove(userId, client);
        // 如果用户还有其他连接则不删Redis在线状态
        taskScheduler.schedule(
                () -> {
                    if (!onlineClients.containsKey(userId)) {
                        redisUtil.delete(CacheKeyUtil.buildCacheKey(CacheKey.USER_ONLINE, userId));
                        log.info("用户真正下线: {}", userId);
                    }
                },
                Instant.now().plusSeconds(5)
        );
    }

    /**
     * 每30秒刷新所有在线用户的Redis TTL
     * pingInterval=25s，30s足够覆盖一轮心跳
     */
    @Scheduled(fixedRate = 30000)
    public void refreshOnlineStatus() {
        if (onlineClients.isEmpty()) {
            return;
        }
        log.debug("刷新在线状态: {}", onlineClients.keySet());
        // 制作快照
        List<Long> userIds = List.copyOf(onlineClients.keySet());
        // 构造Redis键列表
        List<byte[]> keys = userIds
                .stream()
                .map(uid -> CacheKeyUtil.buildCacheKey(
                        CacheKey.USER_ONLINE, uid))
                .map(k -> k.getBytes(StandardCharsets.UTF_8))
                .toList();
        // 批量设置键的TTL
        redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            RedisKeyCommands keyCommands = connection.keyCommands();
            keys.forEach(key ->
                    keyCommands.pExpire(key, 90_000));
            return null;
        });
    }

    /**
     * 处理客户端通过 WebSocket发送的消息
     */
    @OnEvent(MESSAGE_SEND)
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheKey.CONVERSATION, key = "#dto.fromId + ':' + #dto.toId"),
            @CacheEvict(value = CacheKey.CONVERSATION, key = "#dto.toId + ':' + #dto.fromId")
    })
    public void onSendMessage(SocketIOClient client, SendMessageDTO dto, AckRequest ackRequest) {
        Long fromId = client.get(USER_ID);  // 获取用户ID
        Long toId = dto.getToId();  // 获取接收者ID
        String content = dto.getContent();  // 获取消息内容
        log.info("接收到消息: fromId={}, toId={}, content={}", fromId, toId, content);
        // 保存消息
        Message message = messageService.saveMessage(fromId, toId, content);
        // 发送回执(消息发送成功)
        ackRequest.sendAckData();
        // 异步推送消息
        mqUtil.pushChatMessage(message);
    }

    /**
     * 推送消息给指定用户
     */
    @RabbitListener(queues = MQueue.CHAT_PUSH_QUEUE)
    @Transactional(rollbackFor = Exception.class)
    public void pushMessage(Message message) {
        log.info("接收到推送消息: {}", message);
        SocketIOClient client = onlineClients.get(message.getToUserId());
        // 如果用户不在线或连接异常则返回
        if (client == null || !client.isChannelOpen()){
            log.debug("用户userId={} 不在线，等待客服端主动拉取", message.getToUserId());
            return;
        }
        // 用户在线且连接正常则推送消息
        client.sendEvent(MESSAGE_PUSH, message);
        log.debug("推送消息给用户: userId={}, messageId={}", message.getToUserId(), message.getId());
    }

    /**
     * 处理客户端上报的已读位置
     */
    @OnEvent(MESSAGE_READ)
    @Transactional(rollbackFor = Exception.class)
    public void onMessageRead(SocketIOClient client, MessageReadDTO dto) {
        Long userId = client.get(USER_ID);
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

    /**
     * 从握手URL参数获取 token，解析JWT得到 userId
     */
    private Long getUserIdFromToken(SocketIOClient client) {
        String token = client.getHandshakeData().getSingleUrlParam("token");
        return jwtUtil.getUserIdFromJWT(token);
    }
}
