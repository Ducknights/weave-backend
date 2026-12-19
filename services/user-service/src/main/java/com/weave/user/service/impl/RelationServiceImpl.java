package com.weave.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.constant.NotificationType;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.rabbitmq.util.MQUtil;
import com.weave.redis.util.RedisUtil;
import com.weave.user.mapper.RelationMapper;
import com.weave.user.model.constant.CacheSpec;
import com.weave.user.service.RelationService;
import com.weave.user.service.UserInfoService;
import com.weave.user.util.CursorPageLoader;
import com.weave.user.util.CursorPageLoader.CursorRecords;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.model.util.CacheKeyUtil;
import com.weave.redis.constant.CacheKey;
import com.weave.user.model.dto.RelationDto;
import com.weave.user.model.entity.UserRelations;
import com.weave.user.model.eunms.RelationType;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Log4j2
@Service
@RequiredArgsConstructor
public class RelationServiceImpl implements RelationService {

    private final RedisUtil redisUtil;
    private final RelationMapper relationMapper;
    private final UserInfoService userInfoService;
    private final CursorPageLoader cursorPageLoader;
    private final MQUtil mqUtil;

    /**
     * 添加/修改记录 —— userId 与 targetId 之间只能存在一种关系
     */
    @Override
    public void addRecord(RelationDto dto) {
        redisUtil.delete(buildCacheKey(dto));
        redisUtil.delete(buildRecordCacheKey(dto));
        upsertRecord(dto);
        // 关注动作产生一条通知：被关注者收到"xxx 关注了你"
        notifyFollow(dto);
    }

    /**
     * 关注通知。
     * <p>
     * bizId 用<b>关注者ID</b>而不是关系记录ID：同一个人反复关注/取关再关注，
     * 唯一键 (userId, FOLLOW, USER, followerId) 会让它始终命中同一行，
     * 不会因为反复操作在通知列表里刷出一串重复消息。
     */
    private void notifyFollow(RelationDto dto) {
        if (dto == null || dto.type() != RelationType.FOLLOW || dto.targetId() == null) {
            return;
        }
        try {
            mqUtil.sendNotification(NotificationMessageDto.builder()
                    .toUserId(dto.targetId())
                    .actorId(dto.userId())
                    .type(NotificationType.FOLLOW)
                    .bizType("USER")
                    .bizId(dto.userId())
                    .payload("{\"userId\":" + dto.userId() + "}")
                    .build());
        } catch (Exception e) {
            // 通知失败不能影响关注本身
            log.warn("发送关注通知失败: userId={}, targetId={}", dto.userId(), dto.targetId(), e);
        }
    }

    /**
     * 删除记录
     */
    @Override
    public void deleteRecord(RelationDto dto) {
        redisUtil.delete(buildCacheKey(dto));
        redisUtil.delete(buildRecordCacheKey(dto));
        // 删除记录（查询条件在 Service 层构建）
        relationMapper.delete(new LambdaQueryWrapper<UserRelations>()
                .eq(UserRelations::getUserId, dto.userId())
                .eq(UserRelations::getTargetId, dto.targetId())
                .eq(UserRelations::getType, dto.type()));
    }

    /**
     * 游标分页查询用户关系列表
     */
    @Override
    public CursorPageDto<UserBriefDto, String> getUserBriefByRelation(RelationDto dto, Long cursorId, Integer limit) {
        // 取本页记录(缓存优先)
        CursorRecords records = cursorPageLoader.load(buildRecordCacheKey(dto), cursorId, limit,
                CacheSpec.RelationCache.RELATION_RECORDS_CACHE_TTL, queryLimit -> getRecordFromDB(dto, cursorId, queryLimit));
        if (records.ids().isEmpty()) {
            return CursorPageDto.<UserBriefDto, String>builder().items(new ArrayList<>()).hasNext(false).build();
        }
        // 获取用户信息
        Map<Long, UserBriefDto> userMap = userInfoService.getUserInfosByIds(new HashSet<>(records.ids()));
        // 构建结果，按记录顺序排列
        return CursorPageDto.<UserBriefDto, String>builder()
                .items(CursorPageLoader.sortByIds(records.ids(), UserBriefDto::getId, new ArrayList<>(userMap.values())))
                .nextCursorId(String.valueOf(records.cursorId()))
                .hasNext(records.hasNext())
                .build();
    }

    private Map<Long, Long> getRecordFromDB(RelationDto dto, Long cursorId, int limit) {
        limit = Math.min(limit, 20);
        // 游标分页查询 —— 按 id 降序，cursorId 为上一页最后一条的 id
        LambdaQueryWrapper<UserRelations> wrapper = new LambdaQueryWrapper<UserRelations>()
                .eq(UserRelations::getUserId, dto.userId())
                .eq(UserRelations::getType, dto.type())
                .orderByDesc(UserRelations::getId)
                .last("limit " + limit);
        if (cursorId != null && cursorId != 0) {
            wrapper.lt(UserRelations::getId, cursorId);
        }
        // 从数据库中获取记录
        List<UserRelations> relations = relationMapper.selectList(wrapper);
        // 构建记录(目标id -> 记录id)的映射
        Map<Long, Long> records = new LinkedHashMap<>(relations.size());
        for (UserRelations relation : relations) {
            records.put(relation.getTargetId(), relation.getId());
        }
        return records;
    }

    /**
     * 插入或更新关系记录 —— userId 与 targetId 之间只能存在一种关系
     */
    private void upsertRecord(RelationDto dto) {
        UserRelations exist = relationMapper.selectOne(new LambdaQueryWrapper<UserRelations>()
                .eq(UserRelations::getUserId, dto.userId())
                .eq(UserRelations::getTargetId, dto.targetId()));
        if (exist != null) {
            exist.setType(dto.type());
            exist.setCreatedTime(LocalDateTime.now());
            relationMapper.updateById(exist);
        } else {
            relationMapper.insert(new UserRelations(null, dto.userId(), dto.targetId(), dto.type(), LocalDateTime.now()));
        }
    }

    @Override
    public Set<Long> getMutedAndBlockedTargetIds(Long userId) {
        Set<Long> result = new HashSet<>();
        for (RelationType type : List.of(RelationType.MUTE, RelationType.BLOCK)) {
            RelationDto dto = new RelationDto(userId, null, type);
            String cacheKey = buildCacheKey(dto);
            Set<String> cached = redisUtil.getMembersFromSet(cacheKey);
            if (!cached.isEmpty()) {
                cached.stream().map(Long::valueOf).forEach(result::add);
            } else {
                // 查询该用户指定类型的全部目标ID（查询条件在 Service 层构建）
                List<UserRelations> relations = relationMapper.selectList(new LambdaQueryWrapper<UserRelations>()
                        .eq(UserRelations::getUserId, dto.userId())
                        .eq(UserRelations::getType, dto.type())
                        .select(UserRelations::getTargetId)
                        .orderByDesc(UserRelations::getCreatedTime));
                relations.stream().map(UserRelations::getTargetId).forEach(result::add);
            }
        }
        return result;
    }

    /**
     * 预热用户关系缓存
     * <p>
     * 把数据库中该用户的关注/屏蔽/拉黑目标写入对应 SET，
     * 供 {@link #getMutedAndBlockedTargetIds(Long)} 与关系列表快速命中。
     */
    @Override
    public void cacheUserRelation(Long userId) {
        if (userId == null) {
            return;
        }
        for (RelationType type : RelationType.values()) {
            RelationDto dto = new RelationDto(userId, null, type);
            String cacheKey = buildCacheKey(dto);
            List<UserRelations> relations = relationMapper.selectList(new LambdaQueryWrapper<UserRelations>()
                    .eq(UserRelations::getUserId, userId)
                    .eq(UserRelations::getType, type)
                    .select(UserRelations::getTargetId));
            // 先清空再回填，避免历史残留
            redisUtil.delete(cacheKey);
            for (UserRelations relation : relations) {
                redisUtil.addToSet(cacheKey, relation.getTargetId(),
                        CacheSpec.RelationCache.RELATION_INFO_CACHE_TTL);
            }
        }
        log.info("用户关系缓存预热完成: userId={}", userId);
    }

    /**
     * 构建缓存键
     */
    private String buildCacheKey(RelationDto dto) {
        return switch (dto.type()) {
            case FOLLOW -> CacheKeyUtil.buildCacheKey(CacheKey.USER_FOLLOWERS, dto.userId());
            case MUTE -> CacheKeyUtil.buildCacheKey(CacheKey.USER_MUTED_USERS, dto.userId());
            case BLOCK -> CacheKeyUtil.buildCacheKey(CacheKey.USER_BLOCKED_USERS, dto.userId());
        };
    }

    /**
     * 构建关系记录分页缓存键
     */
    private String buildRecordCacheKey(RelationDto dto) {
        return switch (dto.type()) {
            case FOLLOW -> CacheKeyUtil.buildCacheKey(CacheSpec.RelationCache.USER_FOLLOW_RECORDS, dto.userId());
            case MUTE -> CacheKeyUtil.buildCacheKey(CacheSpec.RelationCache.USER_MUTE_RECORDS, dto.userId());
            case BLOCK -> CacheKeyUtil.buildCacheKey(CacheSpec.RelationCache.USER_BLOCK_RECORDS, dto.userId());
        };
    }
}
