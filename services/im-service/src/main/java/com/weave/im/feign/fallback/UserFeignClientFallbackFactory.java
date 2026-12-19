package com.weave.im.feign.fallback;

import com.weave.im.feign.UserFeignClient;
import com.weave.model.model.dto.UserBriefDto;
import lombok.extern.log4j.Log4j2;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * 用户服务不可用时的降级：返回空 Map，调用方按"无昵称"处理。
 * 会话列表不会因为用户服务抖动而整体失败。
 */
@Log4j2
@Component
public class UserFeignClientFallbackFactory implements FallbackFactory<UserFeignClient> {

    @Override
    public UserFeignClient create(Throwable cause) {
        log.error("UserFeignClient 熔断: {}", cause.getMessage());
        return userIds -> {
            log.warn("UserFeignClient.getUserBriefInfosByIds 降级: ids.size={}", userIds != null ? userIds.size() : 0);
            return Collections.<Long, UserBriefDto>emptyMap();
        };
    }
}