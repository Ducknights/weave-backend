package com.weave.recommend.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.weave.recommend.service.RecommendService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/recommend")
@RequiredArgsConstructor
public class RecommendController {

    private final RecommendService recommendService;

    @GetMapping("/post")
    public List<Long> getRecommendations(@RequestParam(required = false) Long userId,
                                         @RequestParam(defaultValue = "10") int limit) {
        log.info("用户 {} 请求推荐，限制数量: {}", userId, limit);
        // limit 的上限校验在 service 层统一收敛（MAX_LIMIT），避免参数注入式的大 limit 打库
        return recommendService.recommend(userId, limit);
    }
}
