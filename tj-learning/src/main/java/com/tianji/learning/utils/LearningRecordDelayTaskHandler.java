package com.tianji.learning.utils;

import com.tianji.common.utils.JsonUtils;
import com.tianji.common.utils.StringUtils;
import com.tianji.learning.domain.po.LearningLesson;
import com.tianji.learning.domain.po.LearningRecord;
import com.tianji.learning.mapper.LearningRecordMapper;
import com.tianji.learning.service.ILearningLessonService;
import io.lettuce.core.resource.Delay;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.DelayQueue;

@RequiredArgsConstructor
@Slf4j
@Component
public class LearningRecordDelayTaskHandler {

    private final StringRedisTemplate redisTemplate;
    private final LearningRecordMapper learningRecordMapper;
    private final ILearningLessonService learningLessonService;
    private final static String RECORD_CACHE_KEY = "learning:record:{}";
    private final DelayQueue<DelayTask<RecordTaskData>> queue = new DelayQueue<>();
    private static volatile boolean begin = true;


    @PostConstruct
    private void init() {
        CompletableFuture.runAsync(this::handleDelayTask);
    }

    @PreDestroy
    private void destroy() {
        begin = false;
        log.debug("延迟任务停止执行");
    }
    public void handleDelayTask() {
        while (begin) {
            try {
                //1.获取到期的延迟任务
                DelayTask<RecordTaskData> task = queue.take();
                //2.查询redis缓存
                RecordTaskData data = task.getData(); //延迟任务
                LearningRecord record = readRecordCache(data.lessonId, data.sectionId);//缓存
                if (record == null) continue;
                //3.比较数据moment
                if(!data.getMoment().equals(record.getMoment())){
                    //不一致 用户还在观看 放弃旧的数据
                    continue;
                }

                // 4.一致 持久化数据到数据库moment
                // 4.1 更新学习记录表
                record.setFinished(null);
                learningRecordMapper.updateById(record);
                // 4.2 更新课表记录
                LearningLesson lesson = new LearningLesson();
                lesson.setId(data.getLessonId());
                lesson.setLatestSectionId(data.getSectionId());
                lesson.setLatestLearnTime(LocalDateTime.now());
                learningLessonService.updateById(lesson);
            } catch (InterruptedException e) {
                log.error("处理延迟任务异常");
            }
        }

    }
    public void addLearningRecordTask(LearningRecord record) {
        //1.添加数据到redis缓存
        writeRecordCache(record);
        //2.提交延迟任务到延迟队列 DelayQueue
        queue.add(new DelayTask<>(new RecordTaskData(record), Duration.ofSeconds(20)));

    }

    public void writeRecordCache(LearningRecord record) {
        log.info("更新学习记录的缓存数据: {}", record);
        //1.数据转换
        try {
            String json = JsonUtils.toJsonStr(new RecordCacheData(record));
            //2.写入redis
            String key = StringUtils.format(RECORD_CACHE_KEY, record.getLessonId());
            redisTemplate.opsForHash().put(key,record.getSectionId().toString(),json);
            //3.添加缓存过期时间
            redisTemplate.expire(key,Duration.ofMinutes(1));
        } catch (Exception e) {
            log.error("更新学习记录的缓存数据失败: {}", record, e);
        }
    }

    public LearningRecord readRecordCache(Long lessonId,Long sectionId) {
        try {
            //1.获取缓存数据
            String key = StringUtils.format(RECORD_CACHE_KEY, lessonId);
            Object cacheData = redisTemplate.opsForHash().get(key, sectionId.toString());
            if (cacheData == null) {
                return null;
            }
            //2 转换数据
            return JsonUtils.toBean(cacheData.toString(), LearningRecord.class);
        } catch (Exception e) {
            log.error("缓存异常",e);
            return null;
        }
    }

    public void cleanRecordCache(Long lessonId, Long sectionId) {
        log.info("清理学习记录的缓存数据: {} {}", lessonId, sectionId);
        //1.删除缓存数据
        String key = StringUtils.format(RECORD_CACHE_KEY, lessonId);
        redisTemplate.opsForHash().delete(key, sectionId.toString());
    }

    @Data
    @NoArgsConstructor
    private static class RecordCacheData {
        private Long id;
        private Integer moment;
        private boolean finished;

        public RecordCacheData(LearningRecord record) {
            this.id = record.getId();
            this.moment = record.getMoment();
            this.finished = record.getFinished();
        }
    }
    @Data
    @NoArgsConstructor
    private static class RecordTaskData{
        private Long lessonId;
        private Long sectionId;
        private Integer moment;

        public RecordTaskData(LearningRecord record) {
            this.lessonId = record.getLessonId();
            this.sectionId = record.getSectionId();
            this.moment = record.getMoment();
        }
    }

}
