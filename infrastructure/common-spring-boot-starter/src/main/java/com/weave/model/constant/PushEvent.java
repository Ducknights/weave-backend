package com.weave.model.constant;

/**
 * Socket.IO 事件名常量。
 * <p>
 * 放在公共模块而不是某一个服务里：事件名是<b>推送生产方</b>（各业务服务）与
 * <b>推送服务端</b>（ws-service）之间的契约，两处各抄一份迟早会不一致。
 * <p>
 * 私信域沿用 {@code message:*}，通知域使用 {@code notification:*}；
 * 两个域共用同一条长连接，靠事件名前缀区分。
 */
public final class PushEvent {

    private PushEvent() {
    }

    /** 客户端在连接上存放用户ID的属性名（仅 ws-service 内部使用） */
    public static final String USER_ID = "userId";

    // ==================== 私信域 ====================
    /** 客户端发送消息（v2 起改走 HTTP，此常量仅作历史兼容/文档用途） */
    public static final String MESSAGE_SEND = "message:send";
    /** 服务端推送消息 */
    public static final String MESSAGE_PUSH = "message:push";
    /** 客户端上报已读（v2 起改走 HTTP，此常量仅作历史兼容/文档用途） */
    public static final String MESSAGE_READ = "message:read";

    // ==================== 通知域 ====================
    /** 服务端推送单条通知 */
    public static final String NOTIFICATION_PUSH = "notification:push";
    /** 服务端推送未读计数 */
    public static final String NOTIFICATION_UNREAD = "notification:unread";
    /** 客户端上报通知已读（v2 起改走 HTTP，此常量仅作历史兼容/文档用途） */
    public static final String NOTIFICATION_READ = "notification:read";
}