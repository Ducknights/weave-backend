package com.weave.message.push;

import com.corundumstudio.socketio.SocketIOClient;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地连接注册表：用户ID -> 该用户在本实例上的全部连接。
 * <p>
 * 与旧实现的区别：旧实现 {@code Map<Long, SocketIOClient>} 一个用户只保留最后一个连接，
 * 多端登录时通知只会到达最后登录的那个端。这里改成 Set，支持同一用户多端在线。
 * <p>
 * 注意：本注册表只反映<b>本实例</b>的连接；跨实例推送必须走 MQ 广播，不能直接读这里。
 */
@Component
public class ConnectionRegistry {

    private final Map<Long, Set<SocketIOClient>> clients = new ConcurrentHashMap<>();

    /**
     * 注册一条连接
     */
    public void add(Long userId, SocketIOClient client) {
        if (userId == null || client == null) {
            return;
        }
        clients.computeIfAbsent(userId, key -> ConcurrentHashMap.newKeySet()).add(client);
    }

    /**
     * 注销一条连接；该用户在本实例上没有连接后，一并移除 key
     */
    public void remove(Long userId, SocketIOClient client) {
        if (userId == null || client == null) {
            return;
        }
        clients.computeIfPresent(userId, (key, set) -> {
            set.remove(client);
            return set.isEmpty() ? null : set;
        });
    }

    /**
     * 获取用户在本实例上的全部连接（可能为空集合）
     */
    public Set<SocketIOClient> get(Long userId) {
        if (userId == null) {
            return Collections.emptySet();
        }
        return clients.getOrDefault(userId, Collections.emptySet());
    }

    /**
     * 用户在本实例上是否有连接
     */
    public boolean contains(Long userId) {
        if (userId == null) {
            return false;
        }
        Set<SocketIOClient> set = clients.get(userId);
        return set != null && !set.isEmpty();
    }

    /**
     * 本实例当前有连接的用户ID快照
     */
    public Set<Long> onlineUserIds() {
        return Set.copyOf(clients.keySet());
    }

    public boolean isEmpty() {
        return clients.isEmpty();
    }

    /**
     * 用于单测/运维排查
     */
    public int connectionCount() {
        return clients.values().stream().mapToInt(Set::size).sum();
    }
}