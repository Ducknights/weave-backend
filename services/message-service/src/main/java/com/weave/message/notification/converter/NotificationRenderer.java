package com.weave.message.notification.converter;

import com.weave.message.notification.model.entity.Notification;
import com.weave.message.notification.model.enums.NotificationType;
import org.springframework.stereotype.Component;

/**
 * 文案渲染器。
 * <p>
 * 文案在<b>读取时</b>渲染而不是写入时快照：昵称改了、聚合人数变了，列表能立刻反映，
 * 不用回写历史行。只有生产者显式给了 content（审核备注、系统公告正文）时才直接用。
 */
@Component
public class NotificationRenderer {

    private static final String FALLBACK_ACTOR = "有人";

    /**
     * 渲染一条通知的展示文案
     *
     * @param notification 通知实体
     * @param actorName    触发者昵称，可为空（系统通知）
     */
    public String render(Notification notification, String actorName) {
        if (notification == null) {
            return "";
        }
        // 生产者给了文案（如"审核驳回：内容不符合规范"）就不再加工
        if (notification.getContent() != null && !notification.getContent().isBlank()) {
            return notification.getContent();
        }
        NotificationType type = notification.getType() == null ? NotificationType.SYSTEM : notification.getType();
        String who = (actorName == null || actorName.isBlank()) ? FALLBACK_ACTOR : actorName;
        int count = notification.getActorCount() == null ? 1 : notification.getActorCount();

        return switch (type) {
            case LIKE -> aggregate(who, count, "赞了你的帖子");
            case COLLECT -> aggregate(who, count, "收藏了你的帖子");
            case COMMENT -> aggregate(who, count, "评论了你的帖子");
            case REPLY -> aggregate(who, count, "回复了你的评论");
            case MENTION -> who + " 在评论中提到了你";
            case FOLLOW -> who + " 关注了你";
            case AUDIT -> "你的投稿审核结果已更新，请查看详情";
            case CLUB -> "你关注的社团有新的动态";
            case SYSTEM -> "系统通知";
        };
    }

    /**
     * 单人时"张三 赞了你的帖子"，多人时"张三 等 12 人赞了你的帖子"
     */
    private String aggregate(String who, int count, String action) {
        if (count <= 1) {
            return who + " " + action;
        }
        return who + " 等 " + count + " 人" + action;
    }
}