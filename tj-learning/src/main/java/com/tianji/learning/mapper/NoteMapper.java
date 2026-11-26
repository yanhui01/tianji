package com.tianji.learning.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tianji.learning.domain.po.Note;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.util.Set;

/**
 * <p>
 * 学习笔记表 Mapper 接口
 * </p>
 *
 * @author yanhui
 */
public interface NoteMapper extends BaseMapper<Note> {

    /**
     * 分页查询全部笔记：排除被隐藏的、采集的、私密的笔记
     */
    Page<Note> queryNotePageBySectionId(
            Page<Note> page,
            @Param("courseId") Long courseId,
            @Param("sectionId") Long sectionId);

    Page<Note> queryNotePage(Page<Note> notePage, @Param("ew") QueryWrapper<Note> wrapper);

    Set<Long> queryNoteGathers(Long id);
}
