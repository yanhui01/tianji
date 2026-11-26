package com.tianji.learning.service.impl;

import cn.hutool.db.DbRuntimeException;
import com.tianji.api.client.course.CourseClient;
import com.tianji.api.dto.course.CourseFullInfoDTO;
import com.tianji.api.dto.leanring.LearningLessonDTO;
import com.tianji.api.dto.leanring.LearningRecordDTO;
import com.tianji.common.autoconfigure.mq.RabbitMqHelper;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.utils.BeanUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.domain.dto.LearningRecordFormDTO;
import com.tianji.learning.domain.po.LearningLesson;
import com.tianji.learning.domain.po.LearningRecord;
import com.tianji.learning.enums.LessonStatus;
import com.tianji.learning.enums.SectionType;
import com.tianji.learning.mapper.LearningRecordMapper;
import com.tianji.learning.service.ILearningRecordService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tianji.learning.utils.LearningRecordDelayTaskHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.validation.constraints.NotNull;
import java.util.List;

/**
 * <p>
 * 学习记录表 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LearningRecordServiceImpl extends ServiceImpl<LearningRecordMapper, LearningRecord> implements ILearningRecordService {

    private final LearningLessonServiceImpl learningLessonService;
    private final CourseClient courseClient;
    private final LearningRecordDelayTaskHandler taskHandler;
    private final RabbitMqHelper mqHelper;

    @Override
    public LearningLessonDTO queryLearningRecordByCourse(Long courseId) {
        //1 获取用户
        Long userId = UserContext.getUser();
        //2 查询课表
        LearningLesson lesson = learningLessonService.queryLearningLessonByCourse(userId, courseId);
        if (lesson == null) {
            return null;
        }
        //3 查询学习记录
        List<LearningRecord> record = lambdaQuery()
                .eq(LearningRecord::getLessonId, lesson.getId())
                .list();
        List<LearningRecordDTO> list = BeanUtils.copyList(record, LearningRecordDTO.class);
        //4 封装dto
        LearningLessonDTO dto = new LearningLessonDTO();
        dto.setId(lesson.getId());
        dto.setLatestSectionId(lesson.getLatestSectionId());
        dto.setRecords(list);
        return dto;
    }

    @Override
    @Transactional
    public void addLearningRecord(LearningRecordFormDTO recordDTO) {
        // 1. 获取用户
        Long userId = UserContext.getUser();
        // 2. 处理学习记录
        boolean finished = false;
        if (recordDTO.getSectionType() == SectionType.VIDEO) {
            // 2.1 处理视频
            finished = handleVideoRecord(userId, recordDTO);
        } else if (recordDTO.getSectionType() == SectionType.EXAM) {
            // 2.2 处理考试
            finished = handleExamRecord(userId, recordDTO);
        }
        if (!finished) {
            return;
        }
        // 3. 处理课表记录
        handleLearningLessonChanges(recordDTO);
        // 4. 发送消息
        mqHelper.send(
                MqConstants.Exchange.LEARNING_EXCHANGE,
                MqConstants.Key.LEARN_SECTION,
                userId
        );
    }


    private void handleLearningLessonChanges(LearningRecordFormDTO recordDTO) {
        // 1. 查询课表
        LearningLesson lesson = learningLessonService.getById(recordDTO.getLessonId());
        if (lesson == null) {
            throw new DbRuntimeException("课表不存在");
        }
        // 2.判断是否有新学完的小节
        boolean allLearned = false;

            // 2.1.更新课表 查看节总数量
            CourseFullInfoDTO cInfo = courseClient.getCourseInfoById(lesson.getCourseId(), false, false);
            if (cInfo == null) {
                throw new DbRuntimeException("课程不存在");
            }
            allLearned = lesson.getLearnedSections() + 1 >= cInfo.getSectionNum();

        learningLessonService.lambdaUpdate()
                .set(LearningLesson::getLearnedSections, lesson.getLearnedSections() + 1)
                .set(lesson.getStatus().getValue() == LessonStatus.NOT_BEGIN.getValue(), LearningLesson::getStatus, LessonStatus.LEARNING.getValue())
                .set(allLearned, LearningLesson::getStatus, LessonStatus.FINISHED.getValue())
                .eq(LearningLesson::getId, recordDTO.getLessonId())
                .update();


    }

    private boolean handleVideoRecord(Long userId, LearningRecordFormDTO recordDTO) {
        //1 查询旧学习记录
        LearningRecord old = queryOldRecord(recordDTO.getLessonId(), recordDTO.getSectionId());
        // 2. 判断学习记录是否存在
        if (old == null) {
            // 3.不存在新增学习记录
            LearningRecord record = BeanUtils.copyBean(recordDTO, LearningRecord.class);
            // 3.2.填充数据
            record.setUserId(userId);
            // 3.3.写入数据库
            boolean success = save(record);
            if (!success) {
                throw new DbRuntimeException("新增学习记录失败");
            }
            return false;
        }

        // 4.存在更新学习记录
        //4.1 判断是否是第一次完成
        boolean finished = !old.getFinished() && recordDTO.getMoment() * 2 >= recordDTO.getDuration();
        if (!finished) {
            LearningRecord record = new LearningRecord();
            record.setLessonId(recordDTO.getLessonId());
            record.setSectionId(recordDTO.getSectionId());
            record.setMoment(recordDTO.getMoment());
            record.setId(old.getId());
            record.setFinished(old.getFinished());
            taskHandler.addLearningRecordTask(record);
            return false;
        }
        boolean success = lambdaUpdate()
                .set(LearningRecord::getFinished, true)
                .set(LearningRecord::getFinishTime, recordDTO.getCommitTime())
                .set(LearningRecord::getMoment, recordDTO.getMoment())
                .eq(LearningRecord::getId, old.getId())
                .update();
        if (!success) {
            throw new DbRuntimeException("更新学习记录失败");
        }
        taskHandler.cleanRecordCache(recordDTO.getLessonId(), recordDTO.getSectionId());
        return true;
    }

    private LearningRecord queryOldRecord( Long lessonId, Long sectionId) {
        //1 查询缓存记录
        LearningRecord record = taskHandler.readRecordCache(lessonId, sectionId);
        //2 如果存在直接返回
        if (record != null) {
            return record;
        }
        //3 未命中从数据库中查
        record = lambdaQuery()
                .eq(LearningRecord::getLessonId, lessonId)
                .eq(LearningRecord::getSectionId, sectionId)
                .one();
        //4 写入缓存
        taskHandler.writeRecordCache(record);
        return record;
    }

    private boolean handleExamRecord(Long userId, LearningRecordFormDTO recordDTO) {
        // 1. 转换po
        LearningRecord record = BeanUtils.copyBean(recordDTO, LearningRecord.class);
        // 2.填充数据
        record.setUserId(userId);
        record.setFinished(true);
        record.setFinishTime(recordDTO.getCommitTime());
        // 3.写入数据库
        boolean success = save(record);
        if (!success) {
            throw new DbRuntimeException("新增考试记录失败");
        }
        return true;
    }
}
