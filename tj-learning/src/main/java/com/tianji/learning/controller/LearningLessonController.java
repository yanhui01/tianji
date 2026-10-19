package com.tianji.learning.controller;

import cn.hutool.db.Page;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.domain.query.PageQuery;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.domain.dto.LearningPlanDTO;
import com.tianji.learning.domain.vo.LearningLessonVO;
import com.tianji.learning.domain.vo.LearningPlanPageVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;
import com.tianji.learning.service.ILearningLessonService;
import com.tianji.learning.domain.po.LearningLesson;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.Collections;

/**
 * <p>
 * 学生课程表 控制器
 * </p>
 *
 * @author yanhui
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/lessons")
@Api(tags = "我的课表相关课程")
public class LearningLessonController {

    private final ILearningLessonService learningLessonService;

    @GetMapping("/page")
    @ApiOperation("分页查询我的课表")
    @ApiImplicitParam(
            name = "user-info",
            value = "用户ID",
            required = true,
            paramType = "header",
            dataType = "string"
    )
    public PageDTO<LearningLessonVO> queryMyLessonPage(PageQuery pageQuery) {
        return learningLessonService.queryMyLessonPage(pageQuery);
    }

    @GetMapping("/now")
    @ApiOperation("查询当前正在学习的课程")
    public LearningLessonVO queryMyCurrentLesson() {
        return learningLessonService.queryMyCurrentLesson();
    }

    @GetMapping("/{courseId}")
    @ApiOperation("查询指定课程")
    public LearningLessonVO queryMyLessonByCourseId(@PathVariable Long courseId) {
        return learningLessonService.queryMyLessonByCourseId(courseId);
    }

    @DeleteMapping("/{courseId}")
    public void removeMyLessonByCourseId(@PathVariable Long courseId) {
        Long userId = UserContext.getUser();
        learningLessonService.removeUserLesson(userId, Collections.singletonList(courseId));
    }

    @GetMapping("/{courseId}/valid")
    @ApiOperation("检查指定课程是否有效")
    public Long checkMyLessonValid(@PathVariable Long courseId) {
        return learningLessonService.checkMyLessonValid(courseId);
    }

    @GetMapping("/{courseId}/count")
    @ApiOperation("统计指定课程的学习人数")
    public Integer countLearningLessonByCourse (@PathVariable Long courseId) {
        return learningLessonService.countLearningLessonByCourse(courseId);
    }
    @PostMapping("/plans")
    @ApiOperation("创建学习计划")
    public void createLearningPlans(@Valid @RequestBody LearningPlanDTO learningPlanDTO) {
        learningLessonService.createLearningPlan(learningPlanDTO.getCourseId(), learningPlanDTO.getFreq());
    }

    @GetMapping("/plans")
    @ApiOperation("查询学习计划")
    public LearningPlanPageVO queryMyPlans (PageQuery pageQuery) {
        return learningLessonService.queryMyPlans(pageQuery);

    }
}
