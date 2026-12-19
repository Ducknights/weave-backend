package com.weave.notification.feign.fallback;

import com.weave.model.model.dto.UserBriefDto;
import com.weave.notification.feign.UserFeignClient;
import lombok.extern.log4j.Log4j2;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * 用户服务不可用时的降级：返回空 Map，文案退回"有人"，通知列表仍然可用。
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