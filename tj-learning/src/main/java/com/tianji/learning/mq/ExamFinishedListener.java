package com.tianji.learning.mq;

import com.tianji.api.dto.leanring.LearningRecordDTO;
import com.tianji.api.dto.leanring.LearningRecordFormDTO;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.utils.BeanUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.domain.po.LearningLesson;
import com.tianji.learning.enums.SectionType;
import com.tianji.learning.service.ILearningLessonService;
import com.tianji.learning.service.ILearningRecordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.lang.annotation.ElementType;

import static com.tianji.common.constants.MqConstants.Exchange.LEARNING_EXCHANGE;

@Component
@RequiredArgsConstructor
@Slf4j
public class ExamFinishedListener {
    private final ILearningLessonService learningLessonService;
    private final ILearningRecordService learningRecordService;

    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(value = "exam.finished.queue",durable = "true"),
            exchange = @Exchange(name = LEARNING_EXCHANGE,type = ExchangeTypes.TOPIC),
            key =  MqConstants.Key.EXAM_FINISHED
    ))
    public void listenExamFinished(LearningRecordFormDTO msg){
        //1.根据课程id查询课程信息去除userid以免后面使用
        LearningLesson lesson = learningLessonService.getById(msg.getLessonId());
        Long userId = lesson.getUserId();
        com.tianji.learning.domain.dto.LearningRecordFormDTO dto = BeanUtils.copyBean(msg, com.tianji.learning.domain.dto.LearningRecordFormDTO.class);
        UserContext.setUser(userId);
        try{
            learningRecordService.addLearningRecord(dto);
        }finally {
            UserContext.removeUser();
        }
    }
}
