package com.weave.notification.exception;

import com.weave.exception.AbstractBusinessException;
import com.weave.model.model.ApiStatus;

/**
 * 通知域业务异常。
 * <p>
 * 与全仓其它服务保持一致：每个服务各自定义一份（只依赖共享的 {@link ApiStatus}）。
 */
public class BusinessException extends AbstractBusinessException {

    public BusinessException(ApiStatus status) {
        super(status);
    }
}