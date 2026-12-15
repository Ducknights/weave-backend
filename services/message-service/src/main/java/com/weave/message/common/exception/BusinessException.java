package com.weave.message.common.exception;

import com.weave.exception.AbstractBusinessException;
import com.weave.model.model.ApiStatus;

public class BusinessException extends AbstractBusinessException {

    public BusinessException(ApiStatus status) {
        super(status);
    }
}
