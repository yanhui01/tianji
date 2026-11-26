package com.tianji.learning.utils;

import com.tianji.learning.mapper.LearningLessonMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class LessonExpireTask {
    private final LearningLessonMapper learningLessonMapper;

    @Scheduled(cron = "0 0 2 * * ?")
    public void expireLesson() {
        log.info("检查过期课程");
        LocalDateTime now = LocalDateTime.now();
        learningLessonMapper.expireLesson(now);
    }
}
