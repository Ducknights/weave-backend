package com.weave.upload.exception;

import com.weave.exception.AbstractBusinessException;
import com.weave.upload.model.enums.UploadApiStatus;

/**
 * 上传服务业务异常，由 exception-spring-boot-starter 的 GlobalExceptionHandler 统一转换。
 */
public class BusinessException extends AbstractBusinessException {

    public BusinessException(UploadApiStatus status) {
        super(status);
    }
}
