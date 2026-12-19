package com.weave.rabbitmq.util;

import com.weave.rabbitmq.constant.MQueue;
import com.weave.rabbitmq.message.CacheMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.model.model.dto.PushTaskDto;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.util.Map;

@Log4j2
@RequiredArgsConstructor
public class MQUtil {

    private final RabbitTemplate rabbitTemplate;

    /**
     * 发送帖子缓存消息
     * @param posts 帖子缓存数据
     */
    public void cachePost(Object posts) {
        try {
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.POST_CACHE_ROUTING_KEY,
                    posts
            );
        } catch (Exception e) {
            log.error("发送帖子缓存消息失败", e);
        }
    }

    /**
     * 发送验证码邮件的方法
     * 使用RabbitMQ消息队列发送验证码邮件
     * @param email 接收验证码的邮箱地址
     */
    public void sendCaptchaCode(String email) {
        try {
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.CAPTCHA_ROUTING_KEY,
                    email
            );
        } catch (Exception e) {
            log.error("{}的验证码发送失败", email,e);
        }
    }

    /**
     * 同步 mySQL中的数据到 ES
     */
    public void sendToES(Object object){
        try{
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.POST_SYNC_ROUTING_KEY,
                    object
            );
        }catch (Exception e){
            log.error("同步到ES失败");
        }
    }

    /**
     * 发送帖子行为消息
     */
    public void sendPostAction(PostActionMessageDto message) {
        try{
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.POST_ACTION_ROUTING_KEY,
                    message
            );
        }catch (Exception e){
            log.error("发送帖子行为消息失败");
        }
    }

    /**
     * 广播一条推送任务（fanout）—— 每个持有长连接的实例都会收到，各自推给本地连接。
     * <p>
     * 私信与通知共用这一条管道：长连接只有一条，接收方只关心"推给谁 + 什么事件 + 什么载荷"，
     * 域之间的差异全在 {@code event} 里。
     * <p>
     * 不能用普通队列 + 竞争消费：那样只有抢到消息的实例能推，用户连在别的实例上就丢了。
     */
    public void push(PushTaskDto task) {
        if (task == null || task.getUserId() == null || task.getEvent() == null) {
            log.warn("推送任务缺少接收者或事件名，已忽略: {}", task);
            return;
        }
        try {
            rabbitTemplate.convertAndSend(MQueue.PUSH_EXCHANGE, "", task);
        } catch (Exception e) {
            log.error("广播推送任务失败: userId={}, event={}", task.getUserId(), task.getEvent(), e);
        }
    }

    /**
     * 发送"创建通知"消息（topic，单点消费落库，失败进死信）
     */
    public void sendNotification(NotificationMessageDto message) {
        try {
            rabbitTemplate.convertAndSend(
                    MQueue.NOTIFICATION_EXCHANGE,
                    MQueue.NOTIFICATION_CREATE_ROUTING_KEY,
                    message
            );
        } catch (Exception e) {
            log.error("发送通知消息失败: {}", message, e);
        }
    }

    /**
     * 异步缓存
     */
    public <T> void asyncCache(Map<String, T> cacheMap, Duration duration) {
        var cacheBatch = CacheMessage.CacheBatch.<T>builder()
                .cacheMap(cacheMap)
                .duration(duration)
                .build();
        try{
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.ASYNC_CACHE_ROUTING_KEY,
                    cacheBatch
            );
        }catch (Exception e){
            log.error("异步缓存失败");
        }
    }

    public void asyncCache(String key, Object value, Duration duration) {
        CacheMessage.CacheOne cacheOne = CacheMessage.CacheOne.builder()
                .key(key)
                .value(value)
                .duration(duration)
                .build();
        try {
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.ASYNC_CACHE_ROUTING_KEY,
                    cacheOne
            );
        } catch (Exception e) {
            log.error("异步缓存失败");
        }
    }

    public void sendResetPasswordEmail(Object obj) {
        try {
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.RESET_PASSWORD_ROUTING_KEY,
                    obj
            );
        } catch (Exception e) {
            log.error("发送重置密码邮件失败");
        }
    }

    /**
     * 推送聊天消息（v2 起由 push(PushTaskDto) 取代，保留到 message-service 下线）
     */
    public void pushChatMessage(Object message) {
        try {
            rabbitTemplate.convertAndSend(
                    MQueue.TOPIC_EXCHANGE,
                    MQueue.CHAT_PUSH_ROUTING_KEY,
                    message
            );
        } catch (Exception e) {
            log.error("推送聊天消息失败", e);
        }
    }
}
