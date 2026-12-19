package com.weave.im.exception;

import com.weave.exception.AbstractBusinessException;
import com.weave.model.model.ApiStatus;

/**
 * 私信域业务异常。
 * <p>
 * 与全仓其它服务保持一致：每个服务各自定义一份（只依赖共享的 {@link ApiStatus}），
 * 不放进 common starter —— 否则异常类型会跨服务共享，错误码也会互相耦合。
 */
public class BusinessException extends AbstractBusinessException {

    public BusinessException(ApiStatus status) {
        super(status);
    }
}