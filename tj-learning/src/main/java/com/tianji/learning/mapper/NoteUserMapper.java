package com.tianji.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tianji.learning.domain.po.NoteUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface NoteUserMapper extends BaseMapper<NoteUser> {
}
