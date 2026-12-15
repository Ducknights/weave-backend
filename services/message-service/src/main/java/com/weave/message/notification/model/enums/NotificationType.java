package com.weave.message.notification.model.enums;

import lombok.Getter;

/**
 * 通知类型。
 * <p>
 * 落库时按枚举名存字符串（VARCHAR），新增类型不需要改表结构。
 * 私信不在此列 —— 私信属于 im 域，有自己的未读口径。
 */
@Getter
public enum NotificationType {

    /** 点赞了帖子 */
    LIKE("赞了你的帖子"),
    /** 收藏了帖子 */
    COLLECT("收藏了你的帖子"),
    /** 评论了帖子 */
    COMMENT("评论了你的帖子"),
    /** 回复了评论 */
    REPLY("回复了你的评论"),
    /** 关注了你 */
    FOLLOW("关注了你"),
    /** 在评论中提到了你 */
    MENTION("在评论中提到了你"),
    /** 投稿审核结果 */
    AUDIT("投稿审核结果"),
    /** 社团活动 */
    CLUB("社团活动"),
    /** 系统公告 */
    SYSTEM("系统通知");

    private final String defaultText;

    NotificationType(String defaultText) {
        this.defaultText = defaultText;
    }
}