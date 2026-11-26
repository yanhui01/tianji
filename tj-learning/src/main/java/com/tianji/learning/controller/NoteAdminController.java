package com.tianji.learning.controller;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.learning.domain.query.NoteAdminPageQuery;
import com.tianji.learning.domain.vo.NoteAdminDetailVO;
import com.tianji.learning.domain.vo.NoteAdminVO;
import com.tianji.learning.service.INoteService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("admin/notes")
@Api(tags = "管理端学习笔记管理")
public class NoteAdminController {

    private final INoteService noteService;

    @ApiOperation("管理端分页查询笔记")
    @GetMapping("/page")
    public PageDTO<NoteAdminVO> queryNotePageForAdmin(NoteAdminPageQuery query){
        return noteService.queryNotePageForAdmin(query);
    }

    @ApiOperation("查询笔记详细信息")
    @GetMapping("/{id}")
    public NoteAdminDetailVO queryNoteDetailForAdmin(@PathVariable("id") Long id){
        return noteService.queryNoteDetailForAdmin(id);
    }

    @ApiOperation("更新笔记隐藏状态")
    @PutMapping("/{id}/hidden/{hidden}")
    public void updateHidden(
            @PathVariable("id") Long id,
            @PathVariable("hidden") Boolean hidden) {
        noteService.updateHidden(id, hidden);
    }
}
