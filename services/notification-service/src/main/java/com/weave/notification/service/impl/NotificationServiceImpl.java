package com.weave.notification.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.weave.notification.exception.BusinessException;
import com.weave.notification.feign.UserFeignClient;
import com.weave.notification.converter.NotificationRenderer;
import com.weave.notification.mapper.NotificationMapper;
import com.weave.notification.model.dto.NotificationPushDto;
import com.weave.notification.model.dto.UnreadTypeCount;
import com.weave.notification.model.entity.Notification;
import com.weave.notification.model.enums.NotificationApiStatus;
import com.weave.model.constant.NotificationType;
import com.weave.notification.model.vo.NotificationVo;
import com.weave.notification.model.vo.UnreadCountVo;
import com.weave.notification.service.NotificationService;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.redis.annotation.RedisCacheEvict;
import com.weave.redis.annotation.RedisCacheable;
import com.weave.redis.constant.CacheKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Log4j2
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    /** 单页上限，防止一次拉爆 */
    private static final int MAX_PAGE_SIZE = 50;
    private static final int DEFAULT_PAGE_SIZE = 20;
    /** 未读数缓存 TTL（秒）：只是兜底，任何写操作都会主动删缓存 */
    private static final int UNREAD_CACHE_TTL_SECONDS = 60;

    private final NotificationMapper notificationMapper;
    private final NotificationRenderer renderer;
    private final UserFeignClient userFeignClient;

    @Override
    @Transactional(rollbackFor = Exception.class)
    @RedisCacheEvict(value = CacheKey.NOTIFICATION_UNREAD, key = "#message.toUserId")
    public Long create(NotificationMessageDto message) {
        // 校验入参
        if (message == null || message.getToUserId() == null) {
            log.warn("通知消息缺少接收者，已忽略: {}", message);
            return null;
        }
        // 自己赞自己、自己评论自己，不产生通知
        if (message.getActorId() != null && message.getActorId().equals(message.getToUserId())) {
            log.debug("忽略自己触发的通知: userId={}, type={}", message.getToUserId(), message.getType());
            return null;
        }
        // 创建通知
        Notification entity = Notification.builder()
                .userId(message.getToUserId())
                .type(message.getType() == null ? NotificationType.SYSTEM : message.getType())
                .bizType(StringUtils.hasText(message.getBizType()) ? message.getBizType() : "SYSTEM")
                .bizId(message.getBizId())
                .actorId(message.getActorId())
                .actorCount(1)
                .title(message.getTitle())
                .content(message.getContent())
                .payload(message.getPayload())
                .isRead(0)
                .createTime(LocalDateTime.now())
                .build();

        if (entity.getBizId() == null) {
            // 没有业务ID就无法去重（唯一键里 NULL 不参与判重），直接插入
            notificationMapper.insert(entity);
        } else {
            notificationMapper.upsert(entity);
            // 回查拿到真实的主键（聚合更新时 id 由唯一键决定，不是自增结果）
            Notification saved = notificationMapper.selectOne(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getUserId, entity.getUserId())
                    .eq(Notification::getType, entity.getType())
                    .eq(Notification::getBizType, entity.getBizType())
                    .eq(Notification::getBizId, entity.getBizId()));
            if (saved != null) {
                entity = saved;
            }
        }
        log.info("通知已写入: userId={}, type={}, bizId={}, actorCount={}",
                entity.getUserId(), entity.getType(), entity.getBizId(), entity.getActorCount());
        return entity.getId();
    }

    /**
     * 组装推送载荷。
     * <p>
     * 放在落库之后单独一步：这里要调用户服务取昵称、要统计未读数，都是慢 IO，
     * 不该占用落库事务，也不该让它们的失败把已经落库的消息送进死信。
     */
    @Override
    public NotificationPushDto buildPushPayload(Long notificationId) {
        if (notificationId == null) {
            return null;
        }
        Notification entity = notificationMapper.selectById(notificationId);
        if (entity == null) {
            log.debug("通知已不存在，跳过推送: notificationId={}", notificationId);
            return null;
        }
        Set<Long> actorIds = entity.getActorId() == null ? Set.of() : Set.of(entity.getActorId());
        return NotificationPushDto.builder()
                .userId(entity.getUserId())
                .notification(toVo(entity, loadActors(actorIds)))
                // 推送要带最新红点：直接查库，不读缓存
                .unreadCount(countUnread(entity.getUserId()))
                .build();
    }

    /**
     * 游标查询，列出用户通知
     */
    @Override
    public CursorPageDto<NotificationVo, String> list(Long userId, String type, Long cursorId, int limit) {
        // 限制单页最大数量，最大为20条
        int size = limit <= 0 ? DEFAULT_PAGE_SIZE : Math.min(limit, MAX_PAGE_SIZE);
        // 构建查询条件，多查询一条用于判断是否有下一页
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getId)
                .last("LIMIT " + (size + 1));
        // 如果指定了类型，则按类型过滤
        if (StringUtils.hasText(type)) {
            wrapper.eq(Notification::getType, parseQueryType(type));
        }
        // 如果指定了游标 ID，则按 ID 过滤
        if (cursorId != null && cursorId > 0) {
            wrapper.lt(Notification::getId, cursorId);
        }
        // 执行查询
        List<Notification> rows = notificationMapper.selectList(wrapper);
        // 判断是否有下一页
        boolean hasNext = rows.size() > size;
        // 则裁剪掉多取的那一条
        List<Notification> page = hasNext ? rows.subList(0, size) : rows;
        // 获取通知中的用户ID集合
        Set<Long> actorIds = page.stream()
                .map(Notification::getActorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // 批量获取用户信息
        Map<Long, UserBriefDto> actors = loadActors(actorIds);
        // 将实体列表转换为 VO 列表
        List<NotificationVo> items = page.stream()
                .map(notification -> toVo(notification, actors))
                .toList();
        // 设置下一页的游标ID
        String nextCursorId = hasNext && !page.isEmpty()
                ? String.valueOf(page.get(page.size() - 1).getId())
                : null;
        // 构建并返回结果
        return CursorPageDto.<NotificationVo, String>builder()
                .items(items)
                .nextCursorId(nextCursorId)
                .hasNext(hasNext)
                .build();
    }

    /**
     * 获取未读消息数
     */
    @Override
    @RedisCacheable(value = CacheKey.NOTIFICATION_UNREAD, key = "#userId",
            expire = UNREAD_CACHE_TTL_SECONDS, isRandom = false)
    public UnreadCountVo unreadCount(Long userId) {
        return countUnread(userId);
    }

    /**
     * 标记已读
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    @RedisCacheEvict(value = CacheKey.NOTIFICATION_UNREAD, key = "#userId")
    public void markRead(Long userId, List<Long> ids, String type) {
        if (ids != null && !ids.isEmpty()) {
            notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                    .eq(Notification::getUserId, userId)
                    .in(Notification::getId, ids)
                    .eq(Notification::getIsRead, 0)
                    .set(Notification::getIsRead, 1)
                    .set(Notification::getReadTime, LocalDateTime.now()));
        } else if (StringUtils.hasText(type)) {
            NotificationType notificationType = parseQueryType(type);
            notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                    .eq(Notification::getUserId, userId)
                    .eq(Notification::getType, notificationType)
                    .eq(Notification::getIsRead, 0)
                    .set(Notification::getIsRead, 1)
                    .set(Notification::getReadTime, LocalDateTime.now()));
        } else {
            log.debug("标记已读未指定 ids/type，已忽略: userId={}", userId);
            return;
        }
    }

    /**
     * 标记全部已读
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    @RedisCacheEvict(value = CacheKey.NOTIFICATION_UNREAD, key = "#userId")
    public void markAllRead(Long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1)
                .set(Notification::getReadTime, LocalDateTime.now()));
    }

    /**
     * 实体 -> VO，文案在这里渲染（见 {@link NotificationRenderer}）
     */
    private NotificationVo toVo(Notification notification, Map<Long, UserBriefDto> actors) {
        UserBriefDto actor = notification.getActorId() == null ? null : actors.get(notification.getActorId());
        String actorName = actor == null ? null : actor.getName();
        return NotificationVo.builder()
                .id(notification.getId())
                .type(notification.getType() == null ? null : notification.getType().name())
                .bizType(notification.getBizType())
                .bizId(notification.getBizId())
                .actorId(notification.getActorId())
                .actorName(actorName)
                .actorAvatar(actor == null ? null : actor.getAvatar())
                .actorCount(notification.getActorCount())
                .title(notification.getTitle())
                .content(renderer.render(notification, actorName))
                .payload(notification.getPayload())
                .read(notification.getIsRead() != null && notification.getIsRead() == 1)
                .createTime(notification.getCreateTime())
                .build();
    }

    /**
     * 批量取触发者信息；用户服务不可用时降级为无昵称（文案回退成"有人"），不影响通知列表可用性
     */
    private Map<Long, UserBriefDto> loadActors(Set<Long> actorIds) {
        Set<Long> ids = actorIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, UserBriefDto> actors = userFeignClient.getUserBriefInfosByIds(ids);
            return actors == null ? Map.of() : actors;
        } catch (Exception e) {
            log.warn("获取通知触发者信息失败，降级为无昵称: actorIds={}", ids, e);
            return new LinkedHashMap<>();
        }
    }

    /**
     * 直接查库统计未读数，不读也不写缓存：写路径取推送值、缓存未命中时都用它
     */
    private UnreadCountVo countUnread(Long userId) {
        Map<String, Long> byType = notificationMapper.countUnreadByType(userId).stream()
                .collect(Collectors.toMap(UnreadTypeCount::getType, UnreadTypeCount::getCnt));
        return UnreadCountVo.builder()
                .byType(byType)
                .build();
    }

    /**
     * 解析查询类型
     */
    private NotificationType parseQueryType(String type) {
        try {
            return NotificationType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(NotificationApiStatus.INVALID_TYPE);
        }
    }
}
