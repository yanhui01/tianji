package com.tianji.learning.service;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.domain.query.PageQuery;
import com.tianji.learning.domain.po.LearningLesson;
import com.baomidou.mybatisplus.extension.service.IService;
import com.tianji.learning.domain.vo.LearningLessonVO;
import com.tianji.learning.domain.vo.LearningPlanPageVO;
import org.hibernate.validator.constraints.Range;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import java.util.List;

/**
 * <p>
 * 学生课程表 服务类
 * </p>
 *
 * @author yanhui
 */
public interface ILearningLessonService extends IService<LearningLesson> {

    void addUserLesson(Long userId, List<Long> courseIds);

    PageDTO<LearningLessonVO> queryMyLessonPage(PageQuery pageQuery);

    LearningLessonVO queryMyCurrentLesson();

    LearningLessonVO queryMyLessonByCourseId(Long courseId);

    void removeUserLesson(Long userId, List<Long> courseIds);

    Long checkMyLessonValid(Long courseId);

    Integer countLearningLessonByCourse(Long courseId);

    LearningLesson queryLearningLessonByCourse(Long userId, Long courseId);

    void createLearningPlan(Long courseId,Integer freq);

    LearningPlanPageVO queryMyPlans(PageQuery pageQuery);
}
