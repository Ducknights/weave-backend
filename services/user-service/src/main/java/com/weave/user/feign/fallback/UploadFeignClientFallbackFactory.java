package com.weave.user.feign.fallback;

import com.weave.model.model.dto.file.FilePresignItem;
import com.weave.model.model.dto.file.FilePresignRequest;
import com.weave.user.exception.BusinessException;
import com.weave.user.feign.UploadFeignClient;
import com.weave.user.model.eunms.UserApiStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * upload-service 不可用时的兜底：直接 503，不返回空 URL。
 */
@Slf4j
@Component
public class UploadFeignClientFallbackFactory implements FallbackFactory<UploadFeignClient> {

    @Override
    public UploadFeignClient create(Throwable cause) {
        return request -> {
            log.error("upload-service 调用失败，无法签发头像上传 URL", cause);
            throw new BusinessException(UserApiStatus.AVATAR_UPLOAD_UNAVAILABLE);
        };
    }
}
