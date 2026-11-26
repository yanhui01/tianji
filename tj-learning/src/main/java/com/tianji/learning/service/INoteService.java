package com.tianji.learning.service;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.learning.domain.dto.NoteFormDTO;
import com.tianji.learning.domain.po.Note;
import com.baomidou.mybatisplus.extension.service.IService;
import com.tianji.learning.domain.query.NoteAdminPageQuery;
import com.tianji.learning.domain.query.NotePageQuery;
import com.tianji.learning.domain.vo.NoteAdminDetailVO;
import com.tianji.learning.domain.vo.NoteAdminVO;
import com.tianji.learning.domain.vo.NoteVO;

/**
 * <p>
 * 学习笔记表 服务类
 * </p>
 *
 * @author yanhui
 */
public interface INoteService extends IService<Note> {

    void saveNote(NoteFormDTO dto);

    void gatherNote(Long id);

    void cancelGatherNote(Long id);

    void updateNote(NoteFormDTO dto);

    void deleteNote(Long id);

    PageDTO<NoteVO> queryNotePage(NotePageQuery query);

    void updateHidden(Long id, Boolean hidden);

    PageDTO<NoteAdminVO> queryNotePageForAdmin(NoteAdminPageQuery query);

    NoteAdminDetailVO queryNoteDetailForAdmin(Long id);
}
