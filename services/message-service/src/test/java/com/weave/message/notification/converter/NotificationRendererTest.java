package com.weave.message.notification.converter;

import com.weave.message.notification.model.entity.Notification;
import com.weave.message.notification.model.enums.NotificationType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 文案渲染是纯函数，不碰数据库和 Redis，所以直接跑单测。
 */
class NotificationRendererTest {

    private final NotificationRenderer renderer = new NotificationRenderer();

    private Notification notification(NotificationType type, Integer actorCount, String content) {
        return Notification.builder()
                .type(type)
                .actorCount(actorCount)
                .content(content)
                .build();
    }

    @Test
    @DisplayName("单个触发者：谁 + 动作")
    void rendersSingleActor() {
        assertEquals("张三 赞了你的帖子", renderer.render(notification(NotificationType.LIKE, 1, null), "张三"));
        assertEquals("李四 关注了你", renderer.render(notification(NotificationType.FOLLOW, 1, null), "李四"));
    }

    @Test
    @DisplayName("多个触发者：谁 等 N 人 + 动作")
    void aggregatesMultipleActors() {
        assertEquals("张三 等 12 人赞了你的帖子", renderer.render(notification(NotificationType.LIKE, 12, null), "张三"));
        assertEquals("王五 等 3 人回复了你的评论", renderer.render(notification(NotificationType.REPLY, 3, null), "王五"));
    }

    @Test
    @DisplayName("生产者给了文案就直接用（审核驳回原因、系统公告正文）")
    void usesProvidedContentVerbatim() {
        String content = "你的投稿《校园夜跑》已被驳回：图片不清晰";
        assertEquals(content, renderer.render(notification(NotificationType.AUDIT, 1, content), null));
    }

    @Test
    @DisplayName("拿不到昵称时用兜底称呼，不能渲染成 null 赞了你的帖子")
    void fallsBackWhenActorMissing() {
        assertEquals("有人 收藏了你的帖子", renderer.render(notification(NotificationType.COLLECT, 1, null), null));
        assertEquals("有人 赞了你的帖子", renderer.render(notification(NotificationType.LIKE, 1, null), "  "));
    }

    @Test
    @DisplayName("actorCount 为空按 1 处理，类型为空按系统通知处理")
    void handlesMissingFields() {
        assertEquals("张三 评论了你的帖子", renderer.render(notification(NotificationType.COMMENT, null, null), "张三"));
        assertEquals("系统通知", renderer.render(notification(null, 1, null), null));
    }

    @Test
    @DisplayName("审计类通知没给文案时给出可读的兜底")
    void auditWithoutContent() {
        assertEquals("你的投稿审核结果已更新，请查看详情",
                renderer.render(notification(NotificationType.AUDIT, 1, null), null));
    }

    @Test
    @DisplayName("null 通知返回空串，不抛异常")
    void nullSafe() {
        assertEquals("", renderer.render(null, "张三"));
    }
}