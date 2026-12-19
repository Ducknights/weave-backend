package com.weave.notification.feign;

import com.weave.model.model.dto.UserBriefDto;
import com.weave.notification.feign.fallback.UserFeignClientFallbackFactory;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;
import java.util.Set;

/**
 * 用户信息 Feign 客户端（通知域）。
 * <p>
 * 命名与包位置遵循全仓约定（与 auth / comment / post / user 服务一致）；
 * 共享的是 DTO（{@link UserBriefDto} 在 common starter 里），客户端接口各服务一份。
 */
@FeignClient(name = "user-service", fallbackFactory = UserFeignClientFallbackFactory.class)
public interface UserFeignClient {

    /**
     * 批量获取用户简要信息（昵称、头像），用于渲染"张三 赞了你的帖子"
     */
    @PostMapping("/api/user/info/batch")
    Map<Long, UserBriefDto> getUserBriefInfosByIds(@RequestBody Set<Long> userIds);
}