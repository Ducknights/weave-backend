package com.weave.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.PostDetailVo;
import com.weave.redis.util.RedisUtil;
import com.weave.user.exception.BusinessException;
import com.weave.user.model.constant.CacheSpec;
import com.weave.user.model.dto.ActionDto;
import com.weave.user.model.eunms.ActionType;
import com.weave.user.model.eunms.UserApiStatus;
import com.weave.user.util.CursorPageLoader;
import com.weave.user.util.CursorPageLoader.CursorRecords;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.model.util.CacheKeyUtil;
import com.weave.user.feign.PostFeignClient;
import com.weave.user.model.entity.UserActions;
import com.weave.user.mapper.ActionMapper;
import com.weave.user.service.ActionService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

@Log4j2
@Service
@RequiredArgsConstructor
public class ActionServiceImpl implements ActionService {

    private final RedisUtil redisUtil;
    private final ActionMapper actionMapper;
    private final PostFeignClient postFeignClient;
    private final CursorPageLoader cursorPageLoader;

    @Override
    public void addRecord(ActionDto dto) {
        UserActions userActions = new UserActions(null, dto.userId(), dto.targetId(), dto.type(), LocalDateTime.now());
        try {
            // 添加记录
            actionMapper.insert(userActions);
            // 删除缓存
            redisUtil.delete(buildCacheKey(dto));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(UserApiStatus.DUPLICATE_RECORD);
        } catch (Exception e) {
            throw new BusinessException(UserApiStatus.SYSTEM_ERROR);
        }
    }

    @Override
    public void deleteRecord(ActionDto dto) {
        try {
            // 删除记录（查询条件在 Service 层构建）
            actionMapper.delete(new LambdaQueryWrapper<UserActions>()
                    .eq(UserActions::getUserId, dto.userId())
                    .eq(UserActions::getTargetId, dto.targetId())
                    .eq(UserActions::getType, dto.type()));
            // 删除缓存
            redisUtil.delete(buildCacheKey(dto));
        } catch (Exception e) {
            throw new BusinessException(UserApiStatus.SYSTEM_ERROR);
        }
    }

    @Override
    public CursorPageDto<PostDetailVo, String> getRecord(ActionDto dto, Long cursorId, Integer limit) {
        // 取本页记录(缓存优先)
        CursorRecords records = cursorPageLoader.load(
                buildCacheKey(dto),
                cursorId, limit,
                CacheSpec.ActionCache.USER_ACTION_CACHE_TTL,
                queryLimit -> getRecordFromDB(dto, cursorId, queryLimit));
        // 判空
        if (records.ids().isEmpty()) {
            return CursorPageDto.<PostDetailVo, String>builder().items(new ArrayList<>()).hasNext(false).build();
        }
        // 通过 Feign 批量获取帖子详情
        List<PostDetailVo> postDetails = postFeignClient.getPostsByIds(records.ids());
        // 构建结果，按记录顺序排列
        return CursorPageDto.<PostDetailVo, String>builder()
                .items(CursorPageLoader.sortByIds(records.ids(), PostDetailVo::getPostId, postDetails))
                .nextCursorId(String.valueOf(records.cursorId()))
                .hasNext(records.hasNext())
                .build();
    }

    private Map<Long, Long> getRecordFromDB(ActionDto dto, Long cursorId, int limit) {
        // 构建游标分页查询条件
        LambdaQueryWrapper<UserActions> wrapper = new LambdaQueryWrapper<UserActions>()
                .select(UserActions::getTargetId, UserActions::getId)
                .eq(UserActions::getUserId, dto.userId())
                .eq(UserActions::getType, dto.type())
                .orderByDesc(UserActions::getId)
                .last("limit " + limit);
        if (cursorId != null && cursorId != 0) {
            wrapper.lt(UserActions::getId, cursorId);
        }
        // 从数据库中获取记录
        List<UserActions> actions = actionMapper.selectList(wrapper);
        // 构建记录(目标id -> 记录id)的映射
        Map<Long, Long> records = new LinkedHashMap<>(actions.size());
        for (UserActions action : actions) {
            records.put(action.getTargetId(), action.getId());
        }
        return records;
    }

    private String buildCacheKey(ActionDto dto) {
        return switch (dto.type()) {
            case LIKE -> CacheKeyUtil.buildCacheKey(CacheSpec.ActionCache.USER_LIKED_POSTS, dto.userId());
            case COLLECT -> CacheKeyUtil.buildCacheKey(CacheSpec.ActionCache.USER_COLLECTED_POSTS, dto.userId());
            case VIEW -> CacheKeyUtil.buildCacheKey(CacheSpec.ActionCache.USER_VIEWED_POSTS, dto.userId());
        };
    }
}
