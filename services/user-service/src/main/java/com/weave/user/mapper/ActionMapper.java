package com.weave.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.weave.user.model.entity.UserActions;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ActionMapper extends BaseMapper<UserActions> {
}