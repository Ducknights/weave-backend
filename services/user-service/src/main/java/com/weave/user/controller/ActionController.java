package com.weave.user.controller;

import com.weave.user.model.dto.ActionDto;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.PostDetailVo;
import lombok.RequiredArgsConstructor;
import com.weave.model.model.ApiResult;
import com.weave.user.model.eunms.UserApiStatus;
import com.weave.user.service.ActionService;
import com.weave.security.util.SecurityUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static com.weave.user.model.eunms.ActionType.COLLECT;
import static com.weave.user.model.eunms.ActionType.LIKE;
import static com.weave.user.model.eunms.ActionType.VIEW;

/**
 * 用户操作控制器
 * 统一处理用户的收藏、点赞、浏览历史等操作
 */
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class ActionController {

    private final ActionService actionService;

    /**
     * 获取用户收藏的帖子列表
     */
    @GetMapping("/{userId}/collect")
    public ResponseEntity<ApiResult<CursorPageDto<PostDetailVo, String>>> getUserCollectedPosts(
            @PathVariable Long userId,
            @RequestParam Long cursorId,
            @RequestParam Integer limit) {
        ActionDto dto = new ActionDto(userId, null, COLLECT);
        CursorPageDto<PostDetailVo, String> pageDto = actionService.getRecord(dto, cursorId, limit);
        return ResponseEntity.ok().body(UserApiStatus.SUCCESS.response(pageDto));
    }

    /**
     * 获取用户点赞的帖子列表
     */
    @GetMapping("/{userId}/like")
    public ResponseEntity<ApiResult<CursorPageDto<PostDetailVo, String>>> getUserLikedPosts(
            @PathVariable Long userId,
            @RequestParam Long cursorId,
            @RequestParam Integer limit) {
        ActionDto dto = new ActionDto(userId, null, LIKE);
        CursorPageDto<PostDetailVo, String> pageDto = actionService.getRecord(dto, cursorId, limit);
        return ResponseEntity.ok().body(UserApiStatus.SUCCESS.response(pageDto));
    }

    /**
     * 获取用户浏览历史记录
     * 仅允许查看自己的历史记录
     */
    @GetMapping("/history")
    public ResponseEntity<ApiResult<CursorPageDto<PostDetailVo, String>>> getUserHistory(
            @RequestParam Long cursorId,
            @RequestParam Integer limit) {
        Long currentUserId = SecurityUtils.getCurrentUserId();
        ActionDto dto = new ActionDto(currentUserId, null, VIEW);
        CursorPageDto<PostDetailVo, String> pageDto = actionService.getRecord(dto, cursorId, limit);
        return ResponseEntity.ok().body(UserApiStatus.SUCCESS.response(pageDto));
    }
}