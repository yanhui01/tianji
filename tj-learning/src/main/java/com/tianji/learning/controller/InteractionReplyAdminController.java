package com.tianji.learning.controller;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.learning.domain.dto.ReplyDTO;
import com.tianji.learning.domain.query.ReplyPageQuery;
import com.tianji.learning.domain.vo.ReplyVO;
import com.tianji.learning.service.IInteractionReplyService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 互动问题的回答或评论 控制器
 * </p>
 *
 * @author yanhui
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/replies")
@Api(tags = "管理端互动问题的回答或评论")
public class InteractionReplyAdminController {

    private final IInteractionReplyService interactionReplyService;

    @GetMapping("/{id}")
    @ApiOperation("管理端查询互动问题的回答或评论")
    public ReplyVO getReply(@PathVariable Long id) {
        return interactionReplyService.getReply(id);
    }

    @GetMapping("/page")
    @ApiOperation("管理端分页查询互动问题的回答或评论")
    public PageDTO<ReplyVO> pageReply(ReplyPageQuery query) {
        return interactionReplyService.pageReply(query,true);
    }

    @PutMapping("/{id}/hidden/{hidden}")
    @ApiOperation("管理端隐藏或显示互动问题的回答或评论")
    public void hiddenReply(@PathVariable Long id, @PathVariable Boolean hidden) {
        interactionReplyService.hiddenReply(id, hidden);
    }
}
