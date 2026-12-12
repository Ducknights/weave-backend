package com.weave.file.controller;

import com.weave.file.model.enums.UploadApiStatus;
import com.weave.file.service.FileUrlService;
import com.weave.model.model.ApiResult;
import com.weave.model.model.dto.file.FileUrlBatchRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 读路径接口（前端经网关调用）。
 * <p>
 * 取代原来分散在 {@code /api/post/file/url} 与 {@code /api/user/avatar} 的两个签名接口：
 * 所有资源的读 URL（帖子图片/视频、头像）都从这里签发。
 * <p>
 * 需要登录（不在网关白名单里），但不做按 Key 的归属校验，原因见 {@link FileUrlService}。
 */
@RestController
@RequestMapping("/api/file")
@RequiredArgsConstructor
public class FileUrlController {

    private final FileUrlService fileUrlService;

    /**
     * 单个 Key 换 URL。
     *
     * @param key    对象 Key，例如 {@code res/12/202412/9f3c.jpg}
     * @param expiry 有效期（秒），默认 3600，服务端夹紧到 [60, 86400]
     */
    @GetMapping("/url")
    public ResponseEntity<ApiResult<String>> getUrl(
            @RequestParam String key,
            @RequestParam(required = false) Integer expiry) {
        return ResponseEntity.ok(UploadApiStatus.SUCCESS.response(fileUrlService.getUrl(key, expiry)));
    }

    /**
     * 批量换 URL —— 列表页应该只调一次：把所有 Key 攒起来一起申请。
     */
    @PostMapping("/urls")
    public ResponseEntity<ApiResult<Map<String, String>>> getUrls(@RequestBody FileUrlBatchRequest request) {
        List<String> keys = request == null ? null : request.keys();
        Integer expiry = request == null ? null : request.expiry();
        return ResponseEntity.ok(UploadApiStatus.SUCCESS.response(fileUrlService.getUrls(keys, expiry)));
    }
}