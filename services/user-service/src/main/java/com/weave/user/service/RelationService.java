package com.weave.user.service;

import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.user.model.dto.RelationDto;

import java.util.Set;

public interface RelationService {
    void addRecord(RelationDto dto);

    void deleteRecord(RelationDto dto);

    CursorPageDto<UserBriefDto, String> getUserBriefByRelation(RelationDto dto, Long cursorId, Integer limit);

    Set<Long> getMutedAndBlockedTargetIds(Long userId);

    /**
     * 预热用户关系缓存：把该用户的关注/屏蔽/拉黑目标写入 Redis 集合。
     */
    void cacheUserRelation(Long userId);
}
