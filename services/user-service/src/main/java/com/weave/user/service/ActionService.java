package com.weave.user.service;

import com.weave.model.model.dto.CursorPageDto;
import com.weave.model.model.dto.PostDetailVo;
import com.weave.user.model.dto.ActionDto;

public interface ActionService {
    void addRecord(ActionDto dto);

    void deleteRecord(ActionDto dto);

    CursorPageDto<PostDetailVo, String> getRecord(ActionDto dto, Long cursorId, Integer limit);
}
