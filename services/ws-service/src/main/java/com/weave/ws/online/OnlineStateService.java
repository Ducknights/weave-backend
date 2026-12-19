package com.weave.ws.online;

import com.weave.model.util.CacheKeyUtil;
import com.weave.redis.constant.CacheKey;
import com.weave.redis.util.RedisUtil;
import com.weave.ws.connection.ConnectionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.redis.connection.RedisKeyCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * 用户在线态：Redis 键 {@code user:online:{userId}}，TTL 90 秒，每 30 秒批量续期。
 * <p>
 * 这不是"连接是否存活"的精确判定，只是一个带 90 秒模糊窗口的近似值：
 * 收到消息后最多 90 秒内不会被认为离线。业务域不要把它当作"必须在线才能写库"的依据。
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class OnlineStateService {

    /** 在线态 TTL，必须大于心跳间隔（Socket.IO pingInterval = 25s） */
    private static final Duration ONLINE_TTL = Duration.ofSeconds(90);
    private static final long ONLINE_TTL_MILLIS = 90_000L;

    private final RedisUtil redisUtil;
    private final StringRedisTemplate redisTemplate;
    private final ConnectionRegistry connectionRegistry;

    private String onlineKey(Long userId) {
        return CacheKeyUtil.buildCacheKey(CacheKey.USER_ONLINE, userId);
    }

    /**
     * 标记用户在线
     */
    public void markOnline(Long userId) {
        if (userId == null) {
            return;
        }
        redisUtil.set(onlineKey(userId), "true", ONLINE_TTL, false);
    }

    /**
     * 标记用户离线
     */
    public void markOffline(Long userId) {
        if (userId == null) {
            return;
        }
        redisUtil.delete(onlineKey(userId));
    }

    /**
     * 是否在线（近似值，见类注释）
     */
    public boolean isOnline(Long userId) {
        return userId != null && redisUtil.hasKey(onlineKey(userId));
    }

    /**
     * 每 30 秒刷新本实例全部在线用户的 TTL。
     * <p>
     * 用 pipeline 批量续期，避免 N 次往返；只续本实例有连接的用户，
     * 因此多实例部署时每个实例各续自己那部分，不会互相覆盖。
     */
    @Scheduled(fixedRate = 30_000)
    public void refreshOnlineStatus() {
        if (connectionRegistry.isEmpty()) {
            return;
        }
        List<byte[]> keys = connectionRegistry.onlineUserIds().stream()
                .map(uid -> onlineKey(uid).getBytes(StandardCharsets.UTF_8))
                .toList();
        log.debug("刷新在线状态: userIds={}", connectionRegistry.onlineUserIds());
        redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            RedisKeyCommands keyCommands = connection.keyCommands();
            keys.forEach(k -> keyCommands.pExpire(k, ONLINE_TTL_MILLIS));
            return null;
        });
    }
}