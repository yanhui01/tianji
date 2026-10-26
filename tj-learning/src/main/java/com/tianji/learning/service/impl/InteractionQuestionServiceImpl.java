package com.tianji.learning.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tianji.api.cache.CategoryCache;
import com.tianji.api.client.course.CatalogueClient;
import com.tianji.api.client.course.CourseClient;
import com.tianji.api.client.search.SearchClient;
import com.tianji.api.client.user.UserClient;
import com.tianji.api.dto.course.CataSimpleInfoDTO;
import com.tianji.api.dto.course.CourseFullInfoDTO;
import com.tianji.api.dto.course.CourseSimpleInfoDTO;
import com.tianji.api.dto.user.UserDTO;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.exceptions.BadRequestException;
import com.tianji.common.utils.BeanUtils;
import com.tianji.common.utils.CollUtils;
import com.tianji.common.utils.StringUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.domain.dto.QuestionFormDTO;
import com.tianji.learning.domain.po.InteractionQuestion;
import com.tianji.learning.domain.po.InteractionReply;
import com.tianji.learning.domain.query.QuestionAdminPageQuery;
import com.tianji.learning.domain.query.QuestionPageQuery;
import com.tianji.learning.domain.vo.QuestionAdminVO;
import com.tianji.learning.domain.vo.QuestionVO;
import com.tianji.learning.enums.QuestionStatus;
import com.tianji.learning.mapper.InteractionQuestionMapper;
import com.tianji.learning.service.IInteractionQuestionService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tianji.learning.service.IInteractionReplyService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 互动提问的问题表 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
public class InteractionQuestionServiceImpl extends ServiceImpl<InteractionQuestionMapper, InteractionQuestion> implements IInteractionQuestionService {
    private final IInteractionReplyService replyService;
    private final UserClient userClient;
    private final CourseClient courseClient;
    private final SearchClient searchClient;
    private final CatalogueClient catalogueClient;
    private final CategoryCache categoryCache;

    @Override
    public void saveQuestion(QuestionFormDTO questionDTO) {
        // 1.获取用户信息
        Long userId = UserContext.getUser();
        // 2.封装vo
        InteractionQuestion question = BeanUtils.copyBean(questionDTO, InteractionQuestion.class);
        question.setUserId(userId);
        // 3.添加到数据库
        save(question);
    }

    @Override
    public PageDTO<QuestionVO> queryQuestionPage(QuestionPageQuery query) {
        //1 做数据校验
        if (query.getCourseId() == null && query.getSectionId() == null) {
            throw new BadRequestException("课程id和小节id不能同时为空");
        }
        //2 分页查询
        Long userId = UserContext.getUser();
        Page<InteractionQuestion> page = lambdaQuery()
                .select(InteractionQuestion.class,info -> !info.getProperty().equals("description"))
                .eq(Boolean.TRUE.equals(query.getOnlyMine()), InteractionQuestion::getUserId, userId)
                .eq(query.getCourseId() != null, InteractionQuestion::getCourseId, query.getCourseId())
                .eq(query.getSectionId() != null, InteractionQuestion::getSectionId, query.getSectionId())
                .eq(InteractionQuestion::getHidden, false)
                .page(query.toMpPageDefaultSortByCreateTimeDesc());
        List<InteractionQuestion> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 3 根据id查询提问者和最近一次回答的信息
        Set<Long> userIds = new HashSet<>();
        Set<Long> answerIds = new HashSet<>();
        //3.1 得到问题当中提问者id 和 最近一次回答者id
        records.forEach(q -> {
            if (!q.getAnonymity()) {
                userIds.add(q.getUserId());//只查询非匿名的id
            }
            answerIds.add(q.getLatestAnswerId());
        });
        // 3.2 根据id 查询 最近一次回答
        answerIds.remove(null);
        Map<Long, InteractionReply> replyMap = new HashMap<>(answerIds.size());
        if (!CollUtils.isEmpty(answerIds)) {
            List<InteractionReply> replies = replyService.listByIds(answerIds);
            for (InteractionReply reply : replies) {
                replyMap.put(reply.getId(), reply);
                if (!reply.getAnonymity()) {
                    userIds.add(reply.getUserId());
                }
            }

        }
        // 3.3 根据id查询用户信息
        userIds.remove(null);
        Map<Long, UserDTO> userMap = new HashMap<>(userIds.size());
        if (!CollUtils.isEmpty(userIds)) {
            List<UserDTO> users = userClient.queryUserByIds(userIds);
            userMap = users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        }

        //4 封装vo
        List<QuestionVO> voList = new ArrayList<>(records.size());
        for (InteractionQuestion r : records) {
            //4.1 将po转换为vo
            QuestionVO vo = BeanUtils.copyBean(r, QuestionVO.class);
            voList.add(vo);
            //4.2 设置提问者信息
            UserDTO userDTO = userMap.get(r.getUserId());
            if (userDTO != null) {
                vo.setUserName(userDTO.getName());
                vo.setUserIcon(userDTO.getIcon());
            }
            //4.3 设置最近一次回答信息
            InteractionReply reply = replyMap.get(r.getLatestAnswerId());
            if (reply != null) {
                vo.setLatestReplyContent(reply.getContent());
                if (!reply.getAnonymity()) {
                    UserDTO user = userMap.get(reply.getUserId());
                    vo.setLatestReplyUser(user.getName());
                }
            }
        }
        return PageDTO.of(page, voList);
    }

    @Override
    public QuestionVO queryQuestionById(Long id) {
        //1 根据id查询问题
        InteractionQuestion question = getById(id);
        //2 检验数据
        if (question == null || question.getHidden()) {
            //没有数据或者时被隐藏了
            return null;
        }
        //查询提问者信息
        UserDTO user = null;
        if (!question.getAnonymity()){
            user = userClient.queryUserById(question.getUserId());
        }
        //3 封装vo
        QuestionVO vo = BeanUtils.copyBean(question, QuestionVO.class);
        if (user != null){
            vo.setUserName(user.getName());
            vo.setUserIcon(user.getIcon());
        }

        return vo;
    }

    @Override
    public PageDTO<QuestionAdminVO> queryQuestionPageAdmin(QuestionAdminPageQuery query) {
        // 1.处理课程名称 得到课程id
        List<Long> courseIds = null;
        if (StringUtils.isNotBlank(query.getCourseName())) {
            courseIds = searchClient.queryCoursesIdByName(query.getCourseName());
            if (CollUtils.isEmpty(courseIds)) {
                return PageDTO.empty(0L,0L);
            }
        }
        //2 分页查询
        Integer status = query.getStatus();
        LocalDateTime begin = query.getBeginTime();
        LocalDateTime end = query.getEndTime();
        Page<InteractionQuestion> page = lambdaQuery()
                .in(courseIds != null, InteractionQuestion::getCourseId, courseIds)
                .eq(status != null, InteractionQuestion::getStatus, status)
                .gt(begin != null, InteractionQuestion::getCreateTime, begin)
                .lt(end != null, InteractionQuestion::getCreateTime, end)
                .page(query.toMpPageDefaultSortByCreateTimeDesc());
        List<InteractionQuestion> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        //3 准备vo需要返回的数据：用户数据 课程数据 章节数据 分类数据
        Set<Long> userIds = new HashSet<>();
        Set<Long> cIds = new HashSet<>();
        Set<Long> cataIds = new HashSet<>();
        // 3.1 获取各种数据的id集合
        for (InteractionQuestion r : records) {
            userIds.add(r.getUserId());
            cIds.add(r.getCourseId());
            cataIds.add(r.getChapterId());
            cataIds.add(r.getSectionId());
        }

        // 3.2 根据id查询用户
        List<UserDTO> users = userClient.queryUserByIds(userIds);
        Map<Long, UserDTO> userMap = new HashMap<>(users.size());
        if (CollUtils.isNotEmpty(users)) {
            userMap = users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        }
        // 3.3 根据id查询 课程
        List<CourseSimpleInfoDTO> cInfos = courseClient.getSimpleInfoList(cIds);
        Map<Long, CourseSimpleInfoDTO> cMap = new HashMap<>(cInfos.size());
        if (CollUtils.isNotEmpty(cInfos)) {
            cMap = cInfos.stream().collect(Collectors.toMap(CourseSimpleInfoDTO::getId,c-> c));
        }
        // 3.4 根据id查询章节
        List<CataSimpleInfoDTO> catas = catalogueClient.batchQueryCatalogue(cataIds);
        Map<Long,String> cataMap = new HashMap<>(catas.size());
        if (CollUtils.isNotEmpty(catas)) {
            cataMap = catas.stream().collect(Collectors.toMap(CataSimpleInfoDTO::getId, CataSimpleInfoDTO::getName));
        }
        // 封装vo
        List<QuestionAdminVO> voList = new ArrayList<>(records.size());
        for (InteractionQuestion q : records) {
            // 将po转换为vo
            QuestionAdminVO vo = BeanUtils.copyBean(q, QuestionAdminVO.class);
            voList.add(vo);
            // 用户信息
            UserDTO user = userMap.get(q.getUserId());
            if(user != null) {
                vo.setUserName(user.getName());
            }
            //课程及分类信息
            CourseSimpleInfoDTO cInfo = cMap.get(q.getCourseId());
            if (cInfo != null) {
                vo.setCourseName(cInfo.getName());
                vo.setCategoryName(categoryCache.getCategoryNames(cInfo.getCategoryIds()));
            }
            //章节信息
            vo.setChapterName(cataMap.get(q.getChapterId()));
            vo.setSectionName(cataMap.get(q.getSectionId()));
        }
        return PageDTO.of(page, voList);
    }

    @Override
    public void updateQuestion(Long id, QuestionFormDTO questionDTO) {
        // 校验参数
        if (id == null) {
            throw new BadRequestException("问题id不能为空");
        }
        //查询是否有提问
        InteractionQuestion question = getById(id);
        if (question == null) {
            throw new BadRequestException("问题不存在");
        }
        // 校验用户
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("用户未登录");
        }
        if (!question.getUserId().equals(userId)) {
            throw new BadRequestException("无权限修改");
        }
        lambdaUpdate()
                .set(InteractionQuestion::getTitle, questionDTO.getTitle())
                .set(InteractionQuestion::getDescription, questionDTO.getDescription())
                .set(InteractionQuestion::getAnonymity, questionDTO.getAnonymity())
                .set(InteractionQuestion::getUpdateTime, LocalDateTime.now())
                .eq(InteractionQuestion::getId, id)
                .update();
    }

    @Override
    public void deleteQuestion(Long id) {
        // 校验参数
        if (id == null) {
            throw new BadRequestException("问题id不能为空");
        }
        //权限校验
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("用户未登录");
        }
        InteractionQuestion question = getById(id);
        if (!question.getUserId().equals(userId)) {
            throw new BadRequestException("无权限删除");
        }
        removeById(id);
    }

    @Override
    public void updateQuestionHidden(Long id, Boolean hidden) {
        // 1.更新问题
        InteractionQuestion question = new InteractionQuestion();
        question.setId(id);
        question.setHidden(hidden);
        updateById(question);
    }

    @Override
    public QuestionAdminVO queryQuestionAdminById(Long id) {
        // 点击查看详情 更改状态
        lambdaUpdate()
                .set(InteractionQuestion::getStatus, QuestionStatus.CHECKED.getValue())
                .eq(InteractionQuestion::getId, id)
                .update();

        // 2 根据id查询互动问题列表
        InteractionQuestion question = getById(id);
        if (question == null) {
            throw new BadRequestException("问题不存在");
        }
        // 3 封装vo
        // 根据各类id查询名称
        QuestionAdminVO vo = BeanUtils.copyBean(question, QuestionAdminVO.class);
        // 根据课程id查询课程信息
        CourseFullInfoDTO cInfo = courseClient.getCourseInfoById(question.getCourseId(), false, true);
        // 根据用户id查询用户信息
        UserDTO user = userClient.queryUserById(question.getUserId());
        // 根据章节id查询章节信息
        Set<Long> cataIds = new HashSet<>();
        cataIds.add(question.getChapterId());
        cataIds.add(question.getSectionId());
        // 收集到map
        List<CataSimpleInfoDTO> catas = catalogueClient.batchQueryCatalogue(cataIds);
        Map<Long, String> cataMap = new HashMap<>(catas.size());
        if (CollUtils.isNotEmpty(catas)) {
            cataMap = catas.stream().collect(Collectors.toMap(CataSimpleInfoDTO::getId, CataSimpleInfoDTO::getName));
        }
        //查询教师名称
        List<UserDTO> teachers = userClient.queryUserByIds(cInfo.getTeacherIds());
        vo.setCategoryName(categoryCache.getCategoryNames(cInfo.getCategoryIds()));
        if (CollUtils.isNotEmpty(teachers)) {
            vo.setTeacherName(teachers.stream().map(UserDTO::getName).collect(Collectors.joining(",")));
        }
        vo.setCourseName(cInfo.getName());
        vo.setChapterName(cataMap.get(question.getChapterId()));
        vo.setSectionName(cataMap.get(question.getSectionId()));
        vo.setUserName(user.getName());
        vo.setUserIcon(user.getIcon());
        return vo;
    }
}
