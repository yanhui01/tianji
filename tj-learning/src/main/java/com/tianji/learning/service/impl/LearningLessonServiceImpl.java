package com.tianji.learning.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tianji.api.client.course.CatalogueClient;
import com.tianji.api.client.course.CourseClient;
import com.tianji.api.dto.IdAndNumDTO;
import com.tianji.api.dto.course.CataSimpleInfoDTO;
import com.tianji.api.dto.course.CourseFullInfoDTO;
import com.tianji.api.dto.course.CourseSimpleInfoDTO;
import com.tianji.common.domain.dto.IdNameDTO;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.domain.query.PageQuery;
import com.tianji.common.exceptions.BadRequestException;
import com.tianji.common.utils.*;
import com.tianji.learning.domain.po.LearningLesson;
import com.tianji.learning.domain.po.LearningRecord;
import com.tianji.learning.domain.po.PointsRecord;
import com.tianji.learning.domain.vo.LearningLessonVO;
import com.tianji.learning.domain.vo.LearningPlanPageVO;
import com.tianji.learning.domain.vo.LearningPlanVO;
import com.tianji.learning.enums.LessonStatus;
import com.tianji.learning.enums.PlanStatus;
import com.tianji.learning.mapper.LearningLessonMapper;
import com.tianji.learning.mapper.LearningRecordMapper;
import com.tianji.learning.mapper.PointsRecordMapper;
import com.tianji.learning.service.ILearningLessonService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tianji.learning.service.IPointsRecordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 学生课程表 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LearningLessonServiceImpl extends ServiceImpl<LearningLessonMapper, LearningLesson> implements ILearningLessonService {

    private final CourseClient courseClient;

    private final CatalogueClient catalogueClient;
    private final LearningRecordMapper recordMapper;
    private final PointsRecordMapper pointsRecordMapper;
    @Override
    @Transactional
    public void addUserLesson(Long userId, List<Long> courseIds) {
        //1 查询课程有效期
        List<CourseSimpleInfoDTO> simpleInfoList = courseClient.getSimpleInfoList(courseIds);
        if (CollUtils.isEmpty(simpleInfoList)) {
            //健壮性判断 课程不存在无法添加
            log.error("课程不存在无法添加");
            return;
        }
        //2 遍历集合处理learningLesson数据
        ArrayList<LearningLesson> list = new ArrayList<>(simpleInfoList.size());
        for (CourseSimpleInfoDTO cInfo : simpleInfoList) {
            LearningLesson learningLesson = new LearningLesson();
            //2.1 获取过期时间
            Integer validDuration = cInfo.getValidDuration();
            if (validDuration != null && validDuration > 0) {
                LocalDateTime now = LocalDateTime.now();
                learningLesson.setCreateTime(now);
                learningLesson.setExpireTime(now.plusMonths(validDuration));
            }
            //2.2 填充userId 和 courseId
            learningLesson.setUserId(userId);
            learningLesson.setCourseId(cInfo.getId());
            list.add(learningLesson);
        }
        //3 批量新增
        saveBatch(list);
    }

    /**
     * 查询我的课程分页列表
     * @param pageQuery
     * @return
     */
    @Override
    public PageDTO<LearningLessonVO> queryMyLessonPage(PageQuery pageQuery) {
        //1 获取当前用户
        Long userId = UserContext.getUser();
        //2 分页查询
        Page<LearningLesson> page = lambdaQuery()
                .eq(LearningLesson::getUserId, userId)// where user_id = {userId}
                .page(pageQuery.toMpPage("latest_learn_time", false));
        List<LearningLesson> records = page.getRecords();
        //健壮性判断
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        //3 查询课程信息
        //3.1 获取课程id
        Map<Long, CourseSimpleInfoDTO> cmap = queryCourseSimpleInfoList(records);
        //4 转换vo
        ArrayList<LearningLessonVO> list = new ArrayList<>(records.size());
        //4.1 遍历LearningLesson转换vo
        for (LearningLesson r : records) {
            //4.2拷贝
            LearningLessonVO vo = BeanUtils.copyBean(r, LearningLessonVO.class);
            //4.3set课程信息
            CourseSimpleInfoDTO dto = cmap.get(r.getCourseId());
            vo.setCourseName(dto.getName());
            vo.setCourseCoverUrl(dto.getCoverUrl());
            vo.setSections(dto.getSectionNum());
            list.add(vo);
        }
        return PageDTO.of(page, list);
    }

    private Map<Long, CourseSimpleInfoDTO> queryCourseSimpleInfoList(List<LearningLesson> records) {
        Set<Long> cIds = records.stream().map(LearningLesson::getCourseId).collect(Collectors.toSet());//Set避免重复收集
        //3.2 查询课程信息
        List<CourseSimpleInfoDTO> cInfoList = courseClient.getSimpleInfoList(cIds);
        //非空判断
        if (CollUtils.isEmpty(cInfoList)) {
            throw  new BadRequestException("课程信息不存在");
        }

        //3.3 把课程集合数据转换未map key courseId value course
        Map<Long, CourseSimpleInfoDTO> cmap = cInfoList.stream().collect(Collectors.toMap(CourseSimpleInfoDTO::getId, c -> c));
        return cmap;
    }

    /**
     * 查询我正在学习的课程
     * @return
     */
    @Override
    public LearningLessonVO queryMyCurrentLesson() {
        //1 获取当前用户id
        Long userId = UserContext.getUser();
        //2 查询当前正在学习的课程
        LearningLesson lesson = lambdaQuery()
                .eq(LearningLesson::getUserId, userId)
                .eq(LearningLesson::getStatus, LessonStatus.LEARNING.getValue())
                .orderByDesc(LearningLesson::getLatestLearnTime)
                .last("limit 1")
                .one();
        //非空判断
        if (lesson == null) {
            return null;
        }
        //3 转换vo
        LearningLessonVO vo = BeanUtils.copyBean(lesson, LearningLessonVO.class);
        //4 查询课程信息
        CourseFullInfoDTO cInfo = courseClient.getCourseInfoById(lesson.getCourseId(), false, false);
        if (cInfo == null) {
            throw new BadRequestException("课程信息不存在");
        }
        vo.setCourseName(cInfo.getName());
        vo.setCourseCoverUrl(cInfo.getCoverUrl());
        vo.setSections(cInfo.getSectionNum());
        //5 统计课表中的课程数量
        Integer courseAmount = lambdaQuery()
                .eq(LearningLesson::getUserId, userId)
                .count();
        vo.setCourseAmount(courseAmount);
        //6 查询小节信息
        List<CataSimpleInfoDTO> catacInfo = catalogueClient.batchQueryCatalogue(Collections.singleton(lesson.getLatestSectionId()));
        if (CollUtils.isNotEmpty(catacInfo)) {
            CataSimpleInfoDTO cataInfo = catacInfo.get(0);
            vo.setLatestSectionName(cataInfo.getName());
            vo.setLatestSectionIndex(cataInfo.getCIndex());
        }
        return vo;
    }

    /**
     * 根据课程id查询课程信息
     * @param courseId
     * @return
     */
    @Override
    public LearningLessonVO queryMyLessonByCourseId(Long courseId) {
        Long userId = UserContext.getUser();
        LearningLesson lesson = lambdaQuery()
                .eq(LearningLesson::getUserId, userId)
                .eq(LearningLesson::getCourseId, courseId)
                .one();
        if (lesson == null) {
            throw new BadRequestException("课程信息不存在");
        }
        LearningLessonVO vo = BeanUtils.copyBean(lesson, LearningLessonVO.class);
        CourseFullInfoDTO cInfo = courseClient.getCourseInfoById(courseId, false, false);
        if (cInfo == null) {
            throw new BadRequestException("课程信息不存在");
        }
        vo.setCourseName(cInfo.getName());
        vo.setCourseCoverUrl(cInfo.getCoverUrl());
        vo.setSections(cInfo.getSectionNum());
        //统计课表中的课程数量
        Integer courseAmount = lambdaQuery().eq(LearningLesson::getUserId, userId).count();
        vo.setCourseAmount(courseAmount);

        List<CataSimpleInfoDTO> catacInfo = catalogueClient.batchQueryCatalogue(Collections.singleton(lesson.getLatestSectionId()));
        if (CollUtils.isNotEmpty(catacInfo)) {
            CataSimpleInfoDTO cataInfo = catacInfo.get(0);
            vo.setLatestSectionName(cataInfo.getName());
            vo.setLatestSectionIndex(cataInfo.getCIndex());
        }
        return vo;
    }

    /**
     * 删除用户课程
     * @param userId
     * @param courseIds
     */
    @Override
    public void removeUserLesson(Long userId, List<Long> courseIds) {
        lambdaUpdate()
                .eq(LearningLesson::getUserId, userId)
                .in(LearningLesson::getCourseId, courseIds)
                .remove();
    }

    /**
     * 校验用户课程是否有效
     * @param courseId
     * @return
     */
    @Override
    public Long checkMyLessonValid(Long courseId) {
        Long userId = UserContext.getUser();
        if (userId == null || courseId == null) {
            return null;
        }
        LearningLesson lesson = lambdaQuery()
                .eq(LearningLesson::getUserId, userId)
                .eq(LearningLesson::getCourseId, courseId)
                .in(LearningLesson::getStatus, LessonStatus.LEARNING.getValue(), LessonStatus.FINISHED.getValue())
                .last("limit 1")
                .one();
        if (lesson == null) {
            throw new BadRequestException("课程信息不存在");
        }
        return lesson.getId();
    }

    @Override
    public Integer countLearningLessonByCourse(Long courseId) {
        Integer count = lambdaQuery()
                .eq(LearningLesson::getCourseId, courseId)
                .in(LearningLesson::getStatus,
                        LessonStatus.NOT_BEGIN.getValue(),
                        LessonStatus.LEARNING.getValue(),
                        LessonStatus.FINISHED.getValue()
                        )
                .count();
        return count == null ? 0 : count;
    }

    @Override
    public LearningLesson queryLearningLessonByCourse(Long userId, Long courseId) {
        return lambdaQuery()
                .eq(LearningLesson::getUserId, userId)
                .eq(LearningLesson::getCourseId, courseId)
                .one();
    }

    @Override
    public void createLearningPlan(Long courseId, Integer freq) {
        //1 根据userId 和 courseId 查询 learningLesson
        Long userId = UserContext.getUser();
        LearningLesson lesson = queryLearningLessonByCourse(userId, courseId);
        /*if (lesson == null) {
            throw new BadRequestException("课程信息不存在");
        }*/
        AssertUtils.isNotNull(lesson,"课程信息不存在");
        //2 修改数据
        LearningLesson l = new LearningLesson();
        l.setId(lesson.getId());
        l.setWeekFreq(freq);
        if (lesson.getPlanStatus() == PlanStatus.NO_PLAN) {
            l.setPlanStatus(PlanStatus.PLAN_RUNNING);
        }
        updateById(l);
    }

    @Override
    public LearningPlanPageVO queryMyPlans(PageQuery pageQuery) {
        LearningPlanPageVO result = new LearningPlanPageVO();
        // 1.获取当前登录用户
        Long userId = UserContext.getUser();
        // 2.获取本周起始时间
        LocalDateTime begin = DateUtils.getWeekBeginTime(LocalDate.now());
        LocalDateTime end = DateUtils.getWeekEndTime(LocalDate.now());
        // 3.查询总的统计数据
        // 3.1. 本周已学习小节数量 select count(1) from ll where user_id = {userId} and finished = 1 and latest_learn_time between {begin} and {end}
        Integer wekFinished = recordMapper.selectCount(new LambdaQueryWrapper<LearningRecord>()
                .eq(LearningRecord::getUserId, userId)
                .eq(LearningRecord::getFinished, true)
                .gt(LearningRecord::getFinishTime, begin)
                .lt(LearningRecord::getFinishTime, end));
        result.setWeekFinished(wekFinished);
        // 3.2. 本周总的计划学习的小节数量
        Integer weekTotalPlan = getBaseMapper().queryTotalPlans(userId);
        result.setWeekTotalPlan(weekTotalPlan);
        // 3.3 本周学习积分
        List<PointsRecord> points = pointsRecordMapper.queryMyPointsToday(userId, begin, end);
        int weekPoints = points.stream().mapToInt(PointsRecord::getPoints).sum();
        result.setWeekPoints(weekPoints);
        // 4. 查询分页数据
        // 4.1. 分页查询课表信息和学习计划信息
        Page<LearningLesson> p = lambdaQuery()
                .eq(LearningLesson::getUserId, userId)
                .eq(LearningLesson::getPlanStatus, PlanStatus.PLAN_RUNNING)
                .in(LearningLesson::getStatus,
                        LessonStatus.NOT_BEGIN.getValue(),
                        LessonStatus.LEARNING.getValue())
                .page(pageQuery.toMpPage("latest_learn_time", false));
        List<LearningLesson> records = p.getRecords();
        if (CollUtils.isEmpty(records)) {
            return result.pageInfo(p.getTotal(), p.getPages(), Collections.emptyList());
        }
        // 4.2. 查询课表对应的课程信息
        Map<Long, CourseSimpleInfoDTO> cmap = queryCourseSimpleInfoList(records);
        // 4.3. 统计每一个课程本周已经学习的小节数量
        List<IdAndNumDTO> list = recordMapper.countLearningSections(userId, begin, end);
        Map<Long, Integer> countMap = IdAndNumDTO.toMap(list);
        // 4.4 封装vo
        List<LearningPlanVO> voList= new ArrayList<>(records.size());
        for (LearningLesson r : records) {
            LearningPlanVO vo = BeanUtils.copyBean(r, LearningPlanVO.class);
            CourseSimpleInfoDTO cInfo = cmap.get(r.getCourseId());
            if (cInfo != null) {
                vo.setCourseName(cInfo.getName());
                vo.setSections(cInfo.getSectionNum());
            }
            Integer num = countMap.get(r.getId());
            vo.setWeekLearnedSections(num == null ? 0 : num);
            voList.add(vo);
        }
        return result.pageInfo(p.getTotal(), p.getPages(), voList);
    }
}
