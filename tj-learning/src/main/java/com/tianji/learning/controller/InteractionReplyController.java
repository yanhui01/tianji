package com.tianji.learning.controller;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.learning.domain.dto.ReplyDTO;
import com.tianji.learning.domain.query.ReplyPageQuery;
import com.tianji.learning.domain.vo.ReplyVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;
import com.tianji.learning.service.IInteractionReplyService;
import com.tianji.learning.domain.po.InteractionReply;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 互动问题的回答或评论 控制器
 * </p>
 *
 * @author yanhui
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/replies")
@Api(tags = "互动问题的回答或评论")
public class InteractionReplyController {

    private final IInteractionReplyService interactionReplyService;

    @PostMapping
    @ApiOperation("添加互动问题的回答或评论")
    public void addReply(@RequestBody ReplyDTO replyDTO) {
        interactionReplyService.addReply(replyDTO);
    }

    @GetMapping("/page")
    @ApiOperation("分页查询互动问题的回答或评论")
    public PageDTO<ReplyVO> pageReply(ReplyPageQuery query) {
        return interactionReplyService.pageReply(query,false);
    }
}
