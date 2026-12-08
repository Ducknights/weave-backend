package com.weave.user.feign;

import com.weave.model.model.dto.file.FilePresignItem;
import com.weave.model.model.dto.file.FilePresignRequest;
import com.weave.user.feign.fallback.UploadFeignClientFallbackFactory;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

/**
 * 调用 upload-service 申请头像直传 URL。
 * <p>
 * 头像只走单次 PUT（体积小），因此只需要 presign 一个接口；
 * confirm（stat 复核 + 写 user_info.avatar + 删旧头像）仍在本服务本地完成。
 */
@FeignClient(name = "upload-service",
        path = "/internal/file",
        configuration = UploadFeignConfig.class,
        fallbackFactory = UploadFeignClientFallbackFactory.class)
public interface UploadFeignClient {

    @PostMapping("/presign")
    List<FilePresignItem> presign(@RequestBody FilePresignRequest request);
}
