package com.weave.message.common.exception;

import com.weave.exception.AbstractBusinessException;
import com.weave.message.im.model.enums.ImApiStatus;

public class BusinessException extends AbstractBusinessException {

    public BusinessException(ImApiStatus status) {
        super(status);
    }
}
