package com.tianji.learning.controller;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.learning.domain.dto.NoteFormDTO;
import com.tianji.learning.domain.query.NotePageQuery;
import com.tianji.learning.domain.vo.NoteVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;
import com.tianji.learning.service.INoteService;
import com.tianji.learning.domain.po.Note;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 学习笔记表 控制器
 * </p>
 *
 * @author yanhui
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/notes")
@Api(tags = "用户端学习笔记管理")
public class NoteController {

    private final INoteService noteService;

    @PostMapping
    @ApiOperation("新增学习笔记")
    public void saveNote(@RequestBody NoteFormDTO dto) {
        noteService.saveNote(dto);
    }

    @PostMapping("/gathers/{id}")
    @ApiOperation("收藏他人笔记")
    public void gatherNote(@PathVariable("id") Long id){
        noteService.gatherNote(id);
    }

    @ApiOperation("取消收藏他人笔记")
    @DeleteMapping("/gathers/{id}")
    public void cancelGatherNote(@PathVariable("id") Long id){
        noteService.cancelGatherNote(id);
    }

    @ApiOperation("修改学习笔记")
    @PutMapping("/{id}")
    public void updateNote(@PathVariable("id") Long id, @RequestBody NoteFormDTO dto) {
        dto.setId(id);
        noteService.updateNote(dto);
    }

    @ApiOperation("删除我的学习笔记")
    @DeleteMapping("/{id}")
    public void deleteNote(@PathVariable("id") Long id) {
        noteService.deleteNote(id);
    }

    @ApiOperation("用户端分页查询")
    @GetMapping("/page")
    public PageDTO<NoteVO> queryNotePage(NotePageQuery query){
        return noteService.queryNotePage(query);
    }
}
