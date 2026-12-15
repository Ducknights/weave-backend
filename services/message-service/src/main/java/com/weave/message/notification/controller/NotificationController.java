package com.weave.message.notification.controller;

import com.weave.message.notification.model.dto.NotificationReadDTO;
import com.weave.message.notification.model.enums.NotificationApiStatus;
import com.weave.message.notification.model.vo.NotificationVo;
import com.weave.message.notification.model.vo.UnreadCountVo;
import com.weave.message.notification.service.NotificationService;
import com.weave.model.model.ApiResult;
import com.weave.model.model.dto.CursorPageDto;
import com.weave.security.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 通知域接口。路由 /api/notification/** 由网关直接指向本服务的通知域，
 * 与私信域的 /api/im/** 分开，前端按需只拉其中之一。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/notification")
public class NotificationController {

    private final NotificationService notificationService;

    /**
     * 通知列表（游标分页，按 id 倒序）
     */
    @GetMapping("/list")
    public ResponseEntity<ApiResult<CursorPageDto<NotificationVo, String>>> list(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long cursorId,
            @RequestParam(defaultValue = "20") int limit) {
        Long userId = SecurityUtils.getCurrentUserId();
        CursorPageDto<NotificationVo, String> page = notificationService.list(userId, type, cursorId, limit);
        return ResponseEntity.ok(NotificationApiStatus.LIST_SUCCESS.response(page));
    }

    /**
     * 未读数：总数 + 按类型分组，一次拿全红点
     */
    @GetMapping("/unread-count")
    public ResponseEntity<ApiResult<UnreadCountVo>> unreadCount() {
        Long userId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(NotificationApiStatus.UNREAD_COUNT_SUCCESS.response(notificationService.unreadCount(userId)));
    }

    /**
     * 标记已读：传 ids 标指定几条，传 type 标该类全部
     */
    @PostMapping("/read")
    public ResponseEntity<ApiResult<Void>> read(@RequestBody NotificationReadDTO dto) {
        Long userId = SecurityUtils.getCurrentUserId();
        notificationService.markRead(userId, dto.getIds(), dto.getType());
        return ResponseEntity.ok(NotificationApiStatus.READ_SUCCESS.response());
    }

    /**
     * 全部标记已读
     */
    @PostMapping("/read-all")
    public ResponseEntity<ApiResult<Void>> readAll() {
        Long userId = SecurityUtils.getCurrentUserId();
        notificationService.markAllRead(userId);
        return ResponseEntity.ok(NotificationApiStatus.READ_SUCCESS.response());
    }

    @GetMapping("/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok().body("通知域运行正常");
    }
}