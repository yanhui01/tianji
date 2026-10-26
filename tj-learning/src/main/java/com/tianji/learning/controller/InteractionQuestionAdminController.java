package com.tianji.learning.controller;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.learning.domain.query.QuestionAdminPageQuery;
import com.tianji.learning.domain.query.QuestionPageQuery;
import com.tianji.learning.domain.vo.QuestionAdminVO;
import com.tianji.learning.service.IInteractionQuestionService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;

/**
 * <p>
 * 互动提问的问题表 控制器
 * </p>
 *
 * @author yanhui
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/questions")
@Api(tags = "管理端互动问答的相关接口")
public class InteractionQuestionAdminController {

    private final IInteractionQuestionService questionService;
    @GetMapping("/page")
    @ApiOperation("管理端分页查询互动问题")
    public PageDTO<QuestionAdminVO> queryQuestionPageAdmin(QuestionAdminPageQuery query){
        return questionService.queryQuestionPageAdmin(query);
    }

    @PutMapping("/{id}/hidden/{hidden}")
    @ApiOperation("隐藏或显示问题")
    public void updateQuestionHidden(@PathVariable Long id, @PathVariable Boolean hidden){
        questionService.updateQuestionHidden(id, hidden);
    }
 
    @GetMapping("/{id}")
    @ApiOperation("管理端根据id查询问题详情")
    public QuestionAdminVO queryQuestionAdminById(@PathVariable Long id){
        return questionService.queryQuestionAdminById(id);
    }

}
