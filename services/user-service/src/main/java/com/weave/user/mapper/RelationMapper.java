package com.weave.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import com.weave.user.model.entity.UserRelations;

@Mapper
public interface RelationMapper extends BaseMapper<UserRelations> {
}