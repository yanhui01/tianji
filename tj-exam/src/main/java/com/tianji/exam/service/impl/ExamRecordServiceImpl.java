package com.tianji.exam.service.impl;


import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.tianji.api.client.course.CatalogueClient;
import com.tianji.api.client.course.CategoryClient;
import com.tianji.api.client.course.CourseClient;
import com.tianji.api.client.learning.LearningClient;
import com.tianji.api.dto.course.CataSimpleInfoDTO;
import com.tianji.api.dto.course.CourseSimpleInfoDTO;
import com.tianji.api.dto.exam.QuestionBizDTO;
import com.tianji.api.dto.exam.QuestionDTO;
import com.tianji.api.dto.leanring.LearningRecordFormDTO;
import com.tianji.common.autoconfigure.mq.RabbitMqHelper;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.domain.query.PageQuery;
import com.tianji.common.enums.SectionType;
import com.tianji.common.exceptions.BizIllegalException;
import com.tianji.common.utils.BeanUtils;
import com.tianji.common.utils.CollUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.exam.domain.dto.ExamRecordDTO;
import com.tianji.exam.domain.dto.ExamSubmissionItem;
import com.tianji.exam.domain.dto.ExamSubmitDTO;
import com.tianji.exam.domain.po.ExamAnswer;
import com.tianji.exam.domain.po.ExamRecord;
import com.tianji.exam.domain.po.Question;
import com.tianji.exam.domain.po.QuestionDetail;
import com.tianji.exam.domain.vo.ExamQuestionVO;
import com.tianji.exam.domain.vo.ExamRecordDetailVO;
import com.tianji.exam.domain.vo.ExamRecordVO;
import com.tianji.exam.domain.vo.QuestionDetailVO;
import com.tianji.exam.repository.ExamRepository;
import com.tianji.exam.service.IExamRecordService;
import com.tianji.exam.service.IQuestionBizService;
import com.tianji.exam.service.IQuestionDetailService;
import com.tianji.exam.service.IQuestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;


import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ExamRecordServiceImpl implements IExamRecordService {
    /***
     ****思路分析：改代码就是在开始答题前先创建一个开始答题的副本，为后续提交，或者继续答题
     ****做好准备。首先答题是需要核验资质的也就是否购买该课程，然后在根据前端传入的数据去找那些
     ****未完成的，若是没有完成就可以将找到的数据接着用，若是没有找到，说明是第一次做，或者上次做完****了，需要新建一条记录，而这是又需要判断是练习还是考试，最后将该条记录存储在数据库中，后续还
     ****需要返回前端需要的题目等等，这些可以直接看代码，逻辑跟前面的一些一模一样
     ***/

    private final LearningClient learningClient;
    private final IQuestionBizService questionBizService;
    private final IQuestionService questionService;
    private final ExamRepository examRepository;
    private final IQuestionDetailService questionDetailService;
    private final RabbitMqHelper mqHelper;
    private final MongoTemplate mongoTemplate;
    private final CourseClient courseClient;
    private final CatalogueClient catalogueClient;

    public ExamQuestionVO startExam(ExamRecordDTO dto) {
    /*    Long userId = UserContext.getUser();
        // 1. 校验购买权限
        Long lessonId = learningClient.isLessonValid(dto.getCourseId());
        if (lessonId == null) {
            throw new BizIllegalException("您还没有购买该课程");
        }
        ExamRecord examRecord;
        // 找“当前未完成”的记录（无论是练习还是考试，只要没做完，优先接着做）
        ExamRecord ongoingRecord = examRepository.findByUserIdAndSectionIdAndFinished(userId, dto.getSectionId(), false);
        if (ongoingRecord != null) {
            // 找到了没做完的，直接续考
            examRecord = ongoingRecord;
        } else {
            // 没找到，说明是第一次做，或者上次做完了，需要新建一条记录
            // 如果是考试，必须检查历史上是否有“已完成”的记录
            if (dto.getType() == 2) {
                boolean hasFinished = examRepository.existsByUserIdAndSectionIdAndFinished(userId, dto.getSectionId(), true);
                if (hasFinished) {
                    throw new BizIllegalException("您已完成该考试，不能重复参加！");
                }
            }
            // 练习直接进这里，正式考试第一次也进这里
            examRecord = createNewRecord(userId, dto);
            examRepository.save(examRecord);
        }

        // 3. 远程调用获取题目列表
        List<QuestionBizDTO> list = questionBizService.queryQuestionIdsByBizIds(Collections.singletonList(dto.getSectionId()));
        if (CollUtils.isEmpty(list)) {
            throw new BizIllegalException("该考试没有题目");
        }

        // 4. 提取题目ID
        List<Long> questionIds = list.stream()
                .map(QuestionBizDTO::getQuestionId)
                .collect(Collectors.toList());

        // 5. 远程调用获取题目详情
        List<QuestionDTO> questionDTOS = questionService.queryQuestionByIds(questionIds);
        if (CollUtils.isEmpty(questionDTOS)) {
            throw new BizIllegalException("该考试没有题目");
        }

        // 6. 组装并返回结果
        ExamQuestionVO vo = new ExamQuestionVO();
        vo.setId(examRecord.getId()); // 关键：返回当前这次考试的记录ID
        vo.setQuestions(BeanUtils.copyList(questionDTOS, QuestionDTO.class));

        return vo;*/

        //1.校验购买权限
        Long lessonId = learningClient.isLessonValid(dto.getCourseId());
        if (lessonId == null) {
            throw new BizIllegalException("您还没有购买该课程");
        }
        //2.查询我的考试记录 不管是否完成 没有完成接接着做
        ExamRecord examRecord;
        Long userId = UserContext.getUser();
        ExamRecord ongoingRecord = examRepository.findByUserIdAndSectionIdAndFinished(userId, dto.getSectionId(), false);
        if (ongoingRecord != null) {
            //找到了没做完的，直接续考
            examRecord = ongoingRecord;
        }else {
            //没找到，说明是第一次做，或者上次做完了，需要新建一条记录
            //校验是否是考试
            if (dto.getType() == 2) {
                boolean hasFinished = examRepository.existsByUserIdAndSectionIdAndFinished(userId, dto.getSectionId(), true);
                if (hasFinished) {
                    throw new BizIllegalException("您已完成该考试，不能重复参加！");
                }
            }
            //新建记录 不管是练习还是考试
            examRecord = createNewRecord(userId, dto);
            examRepository.save(examRecord);
        }
        //3。获取题目id
        List<QuestionBizDTO> questionBizDTOS = questionBizService.queryQuestionIdsByBizIds(Collections.singletonList(dto.getSectionId()));
        if (CollUtils.isEmpty(questionBizDTOS)) {
            throw new BizIllegalException("该考试没有题目");
        }
        List<Long> questionIds = questionBizDTOS.stream().map(QuestionBizDTO::getQuestionId).collect(Collectors.toList());
        //4.获取题目详情
        List<QuestionDTO> questionDTOS = questionService.queryQuestionByIds(questionIds);
        if (CollUtils.isEmpty(questionDTOS)) {
            throw new BizIllegalException("该考试没有题目");
        }
        //5.组装并返回结果
        ExamQuestionVO vo = new ExamQuestionVO();
        vo.setId(examRecord.getId());
        vo.setQuestions(questionDTOS);
        return vo;

    }

    @Override
    public void submitExam(ExamSubmitDTO dto) {
        //1.获取考试记录
        ExamRecord record = examRepository.findById(dto.getId())
                .orElseThrow(() -> new BizIllegalException("考试记录不存在"));
        //2.判断当前考试记录是否是属于当前用户
        Long userId = UserContext.getUser();
        if (!record.getUserId().equals(userId)){
            throw new BizIllegalException("无权限提交他人考试");
        }
        //3.判断当前考试是否已经完成
        if (record.getType() == 2 && record.getFinished()){
            throw new BizIllegalException("考试已经完成，请勿重复提交");
        }
        List<ExamSubmissionItem> answerDetail = dto.getExamDetails();
        if (CollUtils.isEmpty(answerDetail)){
            throw new BizIllegalException("提交的题目不能为空");
        }
        //自动审阅
        Map<Long, String> submitAnswerMap = answerDetail.stream().filter(Objects::nonNull)
                .collect(Collectors.toMap(ExamSubmissionItem::getQuestionId
                        , item -> item.getAnswer() == null ? "" : item.getAnswer()));
        //4.获取问题id根据问题id找到答案
        List<Long> questionIds = answerDetail.stream().map(ExamSubmissionItem::getQuestionId).collect(Collectors.toList());
        List<QuestionDetail> questionDetails = questionDetailService.getBaseMapper().selectBatchIds(questionIds);
        //封装得分
        Map<Long, Integer> ScoreMap = questionService.getBaseMapper().selectBatchIds(questionIds)
                .stream().filter(Objects::nonNull)
                .collect(Collectors.toMap(Question::getId, Question::getScore));
        if (CollUtils.isEmpty(ScoreMap)) {
            throw new BizIllegalException("题目详情不存在");
        }
        //找到问题的答案并封装成map
        if (CollUtils.isEmpty(questionDetails)) {
            throw new BizIllegalException("该考试没有题目和答案");
        }
        Map<Long, QuestionDetail> questionMap = questionDetails.stream().filter(Objects::nonNull)
                .collect(Collectors.toMap(QuestionDetail::getId, q -> q));
        // 准备变量：总分、答题详情列表
        double totalScore = 0.0;
        List<ExamAnswer> recordAnswers = new ArrayList<>();
        for (Long qid : questionIds) {
            QuestionDetail questions = questionMap.get(qid);
            if (questions == null) continue;
            //获取双方的答案
            String submitAnswer = submitAnswerMap.get(qid);
            String standardAnswer = questions.getAnswer();
            //存这道题的答题情况
            ExamAnswer item = new ExamAnswer();
            item.setQuestionId(qid);
            item.setAnswer(submitAnswer);
            boolean isCorrect = Objects.equals(submitAnswer, standardAnswer);
            item.setCorrect(isCorrect);
            // 计算总分
            // 核心算分逻辑：答对加分，答错0分
            int score = isCorrect ? ScoreMap.get(qid) : 0;
            item.setScore(score);
            totalScore += score;
            recordAnswers.add(item);
        }
        // 6. 【最后一步】更新 MongoDB 记录
        record.setScore(totalScore);
        record.setSubmitTime(LocalDateTime.now());// 设置提交时间
        record.setFinished(true);// 标记为已完成
        record.setAnswers(recordAnswers);// 把刚才生成的答题详情存进去
        examRepository.save(record);
        //添加学习记录
        LearningRecordFormDTO recordFormDTO = new LearningRecordFormDTO();
        // 设置小节ID
        recordFormDTO.setSectionId(record.getSectionId());
        // 设置小节类型
        recordFormDTO.setSectionType(SectionType.of(SectionType.EXAM.getValue()));
        Long courseId = record.getCourseId();
        Long lessonId  = learningClient.isLessonValid(courseId);
        if (lessonId  == null) {
            throw new BizIllegalException("您还没有购买该课程");

        }
        recordFormDTO.setLessonId(lessonId);
        recordFormDTO.setCommitTime(record.getSubmitTime());
        //计算考试时长
        LocalDateTime createTime = record.getCreateTime();
        LocalDateTime now = LocalDateTime.now();
        Duration duration = Duration.between(createTime, now);
        recordFormDTO.setMoment((int) duration.getSeconds());
        //发送消息
        mqHelper.send(
                MqConstants.Exchange.LEARNING_EXCHANGE,
                MqConstants.Key.EXAM_FINISHED,
                recordFormDTO);
    }

    @Override
    public PageDTO<ExamRecordVO> getExamRecordPage(PageQuery query) {
        //1.构建分页查询条件
        PageRequest pageable = PageRequest.of(query.getPageNo() - 1,
                query.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createTime"));
        //2构建查询条件
        Query mongoQuery = new Query();
        //3.只查询自己的
        Long userId = UserContext.getUser();
        mongoQuery.addCriteria(Criteria.where("userId").is(userId));
        //查询数据库
        long total = mongoTemplate.count(mongoQuery, ExamRecord.class);
        if (total == 0) return PageDTO.empty(total, 0L);
        //添加分页条件
        mongoQuery.with(pageable);
        //执行查询拿到这页的数据
        List<ExamRecord> records = mongoTemplate.find(mongoQuery, ExamRecord.class);
        if (CollUtils.isEmpty(records)) return PageDTO.empty(0L, 0L);

        //收集课程id和小节id
        Set<Long> cIds = records.stream().map(ExamRecord::getCourseId).collect(Collectors.toSet());
        Set<Long> sIds = records.stream().map(ExamRecord::getSectionId).collect(Collectors.toSet());

        Map<Long, String> cMap = new HashMap<>();
        if (CollUtils.isNotEmpty(cIds)){
            List<CourseSimpleInfoDTO> cInfo = courseClient.getSimpleInfoList(cIds);
            if (CollUtils.isNotEmpty(cInfo)) {
                cMap = cInfo.stream().collect(Collectors.toMap(CourseSimpleInfoDTO::getId,CourseSimpleInfoDTO::getName));
            }
        }else {
            log.error("未查到课程信息");
        }

        Map<Long, String> sMap = new HashMap<>();
        if (CollUtils.isNotEmpty(sIds)){
            List<CataSimpleInfoDTO> sInfo = catalogueClient.batchQueryCatalogue(sIds);
            if (CollUtils.isNotEmpty(sInfo)){
                sMap = sInfo.stream().collect(Collectors.toMap(CataSimpleInfoDTO::getId, CataSimpleInfoDTO::getName));
            }
        }else {
            log.error("未查到小节信息");
        }

        ArrayList<ExamRecordVO> list = new ArrayList<>();
        for (ExamRecord record : records) {
            ExamRecordVO vo = BeanUtils.copyBean(record, ExamRecordVO.class);
            if (record.getSubmitTime() != null && record.getCreateTime() != null) {
                Duration duration = Duration.between(record.getCreateTime(), record.getSubmitTime());
                vo.setDuration((int) duration.getSeconds());
            } else {
                vo.setDuration(0);
            }
            vo.setCourseName(cMap.get(record.getCourseId()));
            vo.setSectionName(sMap.get(record.getSectionId()));
            list.add(vo);
        }
        // 计算总页数
        long pages = (total + query.getPageSize() - 1) / query.getPageSize();
        return new PageDTO<>(total, pages, list);
    }

    @Override
    public List<ExamRecordDetailVO> getExamRecordById(String id) {
        //1.获取考试记录
        ExamRecord examRecord = examRepository.findById(id)
                .orElseThrow(() -> new BizIllegalException("考试记录不存在"));
        List<ExamAnswer> answers = examRecord.getAnswers();
        //2.获取题目id 根据题目id查询题目详细信息
        List<Long> questionIds  = answers.stream().map(ExamAnswer::getQuestionId).collect(Collectors.toList());
        List<QuestionDTO> questionDTOS = questionService.queryQuestionByIds(questionIds);
        if (CollUtils.isEmpty(questionDTOS)) {
            throw new BizIllegalException("题目详情不存在");
        }
        List<QuestionDetail> questionDetails  = questionDetailService.lambdaQuery()
                .in(QuestionDetail::getId, questionIds)
                .list();
        if (CollUtils.isEmpty(questionDetails)){
            throw new BizIllegalException("题目详情数据丢失");
        }
        Map<Long, QuestionDTO> questionMap  = questionDTOS.stream()
                .collect(Collectors.toMap(QuestionDTO::getId, q -> q));

        Map<Long, QuestionDetail> questionDetailMap = questionDetails.stream()
                .collect(Collectors.toMap(QuestionDetail::getId, q -> q));

        List<ExamRecordDetailVO> list = new ArrayList<>();
        for (ExamAnswer answer : answers) {
            //封装外层vo 学生答题情况
            ExamRecordDetailVO vo = new ExamRecordDetailVO();
            vo.setAnswer(answer.getAnswer());
            vo.setCorrect(answer.getCorrect());
            vo.setScore(answer.getScore());

            //封装内层vo 题目详细信息
            QuestionDetailVO questionDetailVO = new QuestionDetailVO();
            questionDetailVO.setId(answer.getQuestionId());
            QuestionDTO questionDTO = questionMap.get(answer.getQuestionId());
            if (questionDTO != null){
                BeanUtils.copyProperties(questionDTO, questionDetailVO);
            }

            QuestionDetail questionDetail = questionDetailMap.get(answer.getQuestionId());
            if (questionDetail != null){
                BeanUtils.copyProperties(questionDetail, questionDetailVO);
            }
            vo.setQuestion(questionDetailVO);
            list.add(vo);
        }
        return list;
    }


    private ExamRecord createNewRecord(Long userId, ExamRecordDTO dto) {
        ExamRecord record = new ExamRecord();
        long id = IdWorker.getId();
        record.setId(String.valueOf(id));
        record.setUserId(userId);
        record.setCourseId(dto.getCourseId());
        record.setSectionId(dto.getSectionId());
        record.setCreateTime(LocalDateTime.now());
        record.setFinished(false);
        record.setScore(0.0);
        record.setType(dto.getType());
        return record;
    }
}