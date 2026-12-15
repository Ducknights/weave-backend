package com.weave.message.push;

/**
 * Socket.IO 事件名常量。
 * <p>
 * 私信域沿用 {@code message:*}，通知域使用 {@code notification:*}；
 * 两个域共用同一条长连接，靠事件名前缀区分。
 */
public final class PushEvent {

    private PushEvent() {
    }

    /** 客户端在连接上存放用户ID的属性名 */
    public static final String USER_ID = "userId";

    // ==================== 私信域 ====================
    /** 客户端发送消息 */
    public static final String MESSAGE_SEND = "message:send";
    /** 服务端推送消息 */
    public static final String MESSAGE_PUSH = "message:push";
    /** 客户端上报已读 */
    public static final String MESSAGE_READ = "message:read";

    // ==================== 通知域 ====================
    /** 服务端推送单条通知 */
    public static final String NOTIFICATION_PUSH = "notification:push";
    /** 服务端推送未读计数 */
    public static final String NOTIFICATION_UNREAD = "notification:unread";
    /** 客户端上报通知已读 */
    public static final String NOTIFICATION_READ = "notification:read";
}