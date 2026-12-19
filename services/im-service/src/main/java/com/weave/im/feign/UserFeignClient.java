package com.weave.im.feign;

import com.weave.im.feign.fallback.UserFeignClientFallbackFactory;
import com.weave.model.model.dto.UserBriefDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;
import java.util.Set;

/**
 * 用户信息 Feign 客户端（私信域）。
 * <p>
 * 命名与包位置遵循全仓约定（与 auth / comment / post / user 服务一致）：
 * {@code <service>.feign.UserFeignClient} + {@code .feign.fallback.UserFeignClientFallbackFactory}。
 * 每个服务声明自己用到的客户端，共享的是 DTO（{@link UserBriefDto} 在 common starter 里）。
 */
@FeignClient(name = "user-service", fallbackFactory = UserFeignClientFallbackFactory.class)
public interface UserFeignClient {

    /**
     * 批量获取用户简要信息（昵称、头像）
     */
    @PostMapping("/api/user/info/batch")
    Map<Long, UserBriefDto> getUserBriefInfosByIds(@RequestBody Set<Long> userIds);
}