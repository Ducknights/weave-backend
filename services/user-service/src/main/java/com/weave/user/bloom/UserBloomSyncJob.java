package com.weave.user.bloom;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.weave.redis.bloom.BloomProperties;
import com.weave.redis.bloom.BloomResource;
import com.weave.redis.bloom.BloomService;
import com.weave.redis.bloom.BloomSyncJob;
import com.weave.user.mapper.UserInfoMapper;
import com.weave.user.model.entity.UserInfo;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * 用户布隆过滤器的预热与对账。
 */
@Component
public class UserBloomSyncJob extends BloomSyncJob {

    private final UserInfoMapper userInfoMapper;

    public UserBloomSyncJob(BloomService bloomService, BloomProperties properties, UserInfoMapper userInfoMapper) {
        super(bloomService, properties);
        this.userInfoMapper = userInfoMapper;
    }

    @Override
    protected BloomResource resource() {
        return BloomResource.USER;
    }

    @Override
    protected List<Object> fetchPage(Object cursor, int limit) {
        LambdaQueryWrapper<UserInfo> query = new LambdaQueryWrapper<UserInfo>().select(UserInfo::getId);
        if (cursor != null) {
            query.gt(UserInfo::getId, cursor);
        }
        query.orderByAsc(UserInfo::getId).last("LIMIT " + limit);
        return toIds(userInfoMapper.selectList(query));
    }

    @Override
    protected List<Object> fetchSince(Instant since, Object cursor, int limit) {
        LambdaQueryWrapper<UserInfo> query = new LambdaQueryWrapper<UserInfo>()
                .select(UserInfo::getId)
                .gt(UserInfo::getCreateTime, LocalDateTime.ofInstant(since, ZoneId.systemDefault()));
        if (cursor != null) {
            query.gt(UserInfo::getId, cursor);
        }
        query.orderByAsc(UserInfo::getId).last("LIMIT " + limit);
        return toIds(userInfoMapper.selectList(query));
    }

    private static List<Object> toIds(List<UserInfo> users) {
        return users.stream()
                .map(UserInfo::getId)
                .filter(Objects::nonNull)
                .map(id -> (Object) id)
                .toList();
    }
}
