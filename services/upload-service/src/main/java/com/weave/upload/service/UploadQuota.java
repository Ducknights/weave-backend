package com.weave.upload.service;

import com.weave.upload.config.UploadQuotaProperties;
import com.weave.upload.exception.BusinessException;
import com.weave.upload.model.enums.UploadApiStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * presign 配额：按用户按小时计文件数。
 * <p>
 * 直传后预签名 URL 本身就是能力凭证，配额放在签发侧统一控制，
 * 避免内容服务/用户服务各写一套限流而口径不一致。
 * <p>
 * 刻意**失败开放**：Redis 不可用时只记警告、不阻塞上传（配额是治理手段，不是正确性前提）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadQuota {

    private static final DateTimeFormatter HOUR_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHH");

    private static final String KEY_PREFIX = "upload:presign:quota:";

    private final StringRedisTemplate redisTemplate;
    private final UploadQuotaProperties properties;

    /**
     * 计数并校验配额；返回本次之前的累计值（仅用于日志）
     */
    public long checkAndIncrease(Long userId, int fileCount) {
        if (!properties.isEnabled() || userId == null || fileCount <= 0) {
            return 0L;
        }
        String key = KEY_PREFIX + userId + ":" + LocalDateTime.now().format(HOUR_FORMATTER);
        try {
            Long current = redisTemplate.opsForValue().increment(key, fileCount);
            if (current != null && current == fileCount) {
                redisTemplate.expire(key, Duration.ofHours(1));
            }
            if (current != null && current > properties.getMaxPresignPerHour()) {
                throw new BusinessException(UploadApiStatus.QUOTA_EXCEEDED);
            }
            return current == null ? 0L : current;
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("presign 配额检查失败，按失败开放处理: userId={}, count={}", userId, fileCount, e);
            return 0L;
        }
    }
}
