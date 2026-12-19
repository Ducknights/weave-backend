package com.weave.ws.push;

import com.corundumstudio.socketio.SocketIOClient;
import com.weave.ws.connection.ConnectionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * 统一推送门面 —— 只向<b>本实例</b>上该用户的连接发消息。
 * <p>
 * 跨实例投递由 MQ 广播完成：事件先发到 fanout 交换机，每个实例各有一条匿名队列，
 * 收到后各自调用本类推送本地连接。
 * 因此调用方<b>不要</b>假设"push 返回 0 就是用户离线"，那只能说明用户没有连在当前实例上。
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class PushService {

    private final ConnectionRegistry connectionRegistry;

    /**
     * 向用户在本实例上的全部连接推送事件
     *
     * @param userId  接收者
     * @param event   事件名，见 {@link com.weave.model.constant.PushEvent}
     * @param payload 载荷
     * @return 实际推送成功的连接数（0 表示该用户没有连在当前实例上）
     */
    public int push(Long userId, String event, Object payload) {
        if (userId == null) {
            return 0;
        }
        Set<SocketIOClient> clients = connectionRegistry.get(userId);
        if (clients.isEmpty()) {
            return 0;
        }
        int sent = 0;
        for (SocketIOClient client : clients) {
            try {
                if (client.isChannelOpen()) {
                    client.sendEvent(event, payload);
                    sent++;
                }
            } catch (Exception e) {
                // 单个连接推送失败不影响同一用户的其他端
                log.warn("推送失败: userId={}, event={}, sessionId={}", userId, event, client.getSessionId(), e);
            }
        }
        return sent;
    }

    /**
     * 用户当前是否连在本实例上
     */
    public boolean isConnected(Long userId) {
        return connectionRegistry.contains(userId);
    }
}