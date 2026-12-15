package com.weave.message.notification.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.weave.message.common.exception.BusinessException;
import com.weave.message.common.feign.UserInfoFeign;
import com.weave.message.notification.converter.NotificationRenderer;
import com.weave.message.notification.mapper.NotificationMapper;
import com.weave.message.notification.model.dto.NotificationPushDto;
import com.weave.message.notification.model.entity.Notification;
import com.weave.message.notification.model.enums.NotificationApiStatus;
import com.weave.message.notification.model.enums.NotificationType;
import com.weave.message.notification.model.vo.NotificationVo;
import com.weave.message.notification.model.vo.UnreadCountVo;
import com.weave.message.notification.service.NotificationService;
import com.weave.message.notification.service.NotificationUnreadCache;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.model.dto.UserBriefDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Log4j2
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    /** 单页上限，防止一次拉爆 */
    private static final int MAX_PAGE_SIZE = 50;
    private static final int DEFAULT_PAGE_SIZE = 20;

    private final NotificationMapper notificationMapper;
    private final NotificationUnreadCache unreadCache;
    private final NotificationRenderer renderer;
    private final UserInfoFeign userInfoFeign;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public NotificationPushDto create(NotificationMessageDto message) {
        if (message == null || message.getUserId() == null) {
            log.warn("通知消息缺少接收者，已忽略: {}", message);
            return null;
        }
        // 自己赞自己、自己评论自己，不产生通知
        if (message.getActorId() != null && message.getActorId().equals(message.getUserId())) {
            log.debug("忽略自己触发的通知: userId={}, type={}", message.getUserId(), message.getType());
            return null;
        }

        Notification entity = Notification.builder()
                .userId(message.getUserId())
                .type(parseCreateType(message.getType()))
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
            // 回查拿到真实的聚合人数、主键与创建时间
            Notification saved = notificationMapper.selectOne(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getUserId, entity.getUserId())
                    .eq(Notification::getType, entity.getType())
                    .eq(Notification::getBizType, entity.getBizType())
                    .eq(Notification::getBizId, entity.getBizId()));
            if (saved != null) {
                entity = saved;
            }
        }

        unreadCache.evict(entity.getUserId());
        UnreadCountVo unread = unreadCache.get(entity.getUserId());
        Set<Long> actorIds = entity.getActorId() == null ? Set.of() : Set.of(entity.getActorId());
        NotificationVo vo = toVo(entity, loadActors(actorIds));
        log.info("通知已写入: userId={}, type={}, bizId={}, actorCount={}",
                entity.getUserId(), entity.getType(), entity.getBizId(), entity.getActorCount());
        return NotificationPushDto.builder()
                .userId(entity.getUserId())
                .notification(vo)
                .unreadCount(unread)
                .build();
    }

    @Override
    public CursorPageDto<NotificationVo, String> list(Long userId, String type, Long cursorId, int limit) {
        int size = limit <= 0 ? DEFAULT_PAGE_SIZE : Math.min(limit, MAX_PAGE_SIZE);

        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getId)
                .last("LIMIT " + (size + 1));
        if (StringUtils.hasText(type)) {
            wrapper.eq(Notification::getType, parseQueryType(type));
        }
        if (cursorId != null && cursorId > 0) {
            wrapper.lt(Notification::getId, cursorId);
        }

        List<Notification> rows = notificationMapper.selectList(wrapper);
        boolean hasNext = rows.size() > size;
        List<Notification> page = hasNext ? rows.subList(0, size) : rows;

        Set<Long> actorIds = page.stream()
                .map(Notification::getActorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, UserBriefDto> actors = loadActors(actorIds);

        List<NotificationVo> items = page.stream()
                .map(notification -> toVo(notification, actors))
                .toList();

        String nextCursorId = hasNext && !page.isEmpty()
                ? String.valueOf(page.get(page.size() - 1).getId())
                : null;
        return CursorPageDto.<NotificationVo, String>builder()
                .items(items)
                .nextCursorId(nextCursorId)
                .hasNext(hasNext)
                .build();
    }

    @Override
    public UnreadCountVo unreadCount(Long userId) {
        return unreadCache.get(userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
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
        unreadCache.evict(userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markAllRead(Long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1)
                .set(Notification::getReadTime, LocalDateTime.now()));
        unreadCache.evict(userId);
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
            Map<Long, UserBriefDto> actors = userInfoFeign.getUserInfosByIds(ids);
            return actors == null ? Map.of() : actors;
        } catch (Exception e) {
            log.warn("获取通知触发者信息失败，降级为无昵称: actorIds={}", ids, e);
            return new LinkedHashMap<>();
        }
    }

    private NotificationType parseCreateType(String type) {
        if (!StringUtils.hasText(type)) {
            return NotificationType.SYSTEM;
        }
        try {
            return NotificationType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warn("未知通知类型 {}，按 SYSTEM 处理", type);
            return NotificationType.SYSTEM;
        }
    }

    private NotificationType parseQueryType(String type) {
        try {
            return NotificationType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(NotificationApiStatus.INVALID_TYPE);
        }
    }
}