package com.tianji.learning.service.impl;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tianji.api.client.remark.RemarkClient;
import com.tianji.api.client.user.UserClient;
import com.tianji.api.dto.user.UserDTO;
import com.tianji.common.autoconfigure.mq.RabbitMqHelper;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.utils.BeanUtils;
import com.tianji.common.utils.CollUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.domain.dto.ReplyDTO;
import com.tianji.learning.domain.po.InteractionQuestion;
import com.tianji.learning.domain.po.InteractionReply;
import com.tianji.learning.domain.query.ReplyPageQuery;
import com.tianji.learning.domain.vo.ReplyVO;
import com.tianji.learning.enums.QuestionStatus;
import com.tianji.learning.mapper.InteractionQuestionMapper;
import com.tianji.learning.mapper.InteractionReplyMapper;
import com.tianji.learning.service.IInteractionQuestionService;
import com.tianji.learning.service.IInteractionReplyService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

import static com.tianji.common.constants.Constant.DATA_FIELD_NAME_CREATE_TIME;
import static com.tianji.common.constants.Constant.DATA_FIELD_NAME_LIKED_TIME;

/**
 * <p>
 * 互动问题的回答或评论 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
public class InteractionReplyServiceImpl extends ServiceImpl<InteractionReplyMapper, InteractionReply> implements IInteractionReplyService {

    private final InteractionQuestionMapper questionMapper;
    private final UserClient userClient;
    private final RemarkClient remarkClient;
    private final RabbitMqHelper mqHelper;

    @Override
    public void addReply(ReplyDTO replyDTO) {
        // 1. 获取当前用户
        Long userId = UserContext.getUser();
        // 2. 转换数据
        InteractionReply reply = BeanUtils.copyBean(replyDTO, InteractionReply.class);
        reply.setUserId(userId);
        // 3. 保存数据
        save(reply);
        // 4.判断是否是回答
        boolean isAnswer = replyDTO.getAnswerId() == null;
        if (!isAnswer) {
            //4.1 是评论 增加评论次数
            lambdaUpdate()
                    .setSql("reply_times = reply_times + 1")
                    .eq(InteractionReply::getId, replyDTO.getAnswerId())
                    .update();

        }
        // 5 修改问题表最近一次回答的id 状态 次数
        boolean status = replyDTO.getIsStudent();
        questionMapper.update(null,
                Wrappers.<InteractionQuestion>lambdaUpdate()
                        .eq(InteractionQuestion::getId, replyDTO.getQuestionId())
                        .set(isAnswer, InteractionQuestion::getLatestAnswerId, reply.getAnswerId())
                        .setSql(isAnswer, "answer_times = answer_times + 1")
                        .set(status, InteractionQuestion::getStatus, QuestionStatus.UN_CHECK.getValue())
        );

        // 6. 发送消息给mq
        if (isAnswer) {
            mqHelper.send(
                    MqConstants.Exchange.LEARNING_EXCHANGE,
                    MqConstants.Key.WRITE_REPLY,
                    userId
            );
        }
    }

    @Override
    public PageDTO<ReplyVO> pageReply(ReplyPageQuery query, boolean forAdmin) {
        // 1. 参数校验
        Long questionId = query.getQuestionId();
        Long answerId = query.getAnswerId();
        if (answerId == null && questionId == null) {
            throw new IllegalArgumentException("参数错误");
        }
        // 标记当前是查询问题下的回答
        boolean isQueryAnswer = questionId != null;
        // 2. 分页查询
        Page<InteractionReply> page = lambdaQuery()
                .eq(isQueryAnswer, InteractionReply::getQuestionId, questionId)
                .eq(InteractionReply::getAnswerId, isQueryAnswer ? 0L : answerId)
                .eq(!forAdmin, InteractionReply::getHidden, false)
                .page(query.toMpPage(
                        new OrderItem(DATA_FIELD_NAME_LIKED_TIME, false),
                        new OrderItem(DATA_FIELD_NAME_CREATE_TIME, true)));
        List<InteractionReply> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 创建集合用来存储各种id

        // 2.1 创建集合用来存储用户id
        Set<Long> userIds = new HashSet<>();
        Set<Long> answerIds = new HashSet<>();
        for (InteractionReply r : records) {
            if (!r.getAnonymity() || forAdmin) {
                userIds.add(r.getUserId());
            }
            userIds.add(r.getTargetUserId());
            answerIds.add(r.getId());
        }

        userIds.remove(null);
        Map<Long, UserDTO> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            // 2.3 根据用户id查询用户数据
            List<UserDTO> users = userClient.queryUserByIds(userIds);
             userMap = users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        }
        // 3. 转换数据
        Set<Long> bizLiked = remarkClient.isBizLiked(answerIds);
        List<ReplyVO> voList = new ArrayList<>(records.size());
        for (InteractionReply r : records) {
            ReplyVO vo = BeanUtils.copyBean(r, ReplyVO.class);
            voList.add(vo);
            if (!r.getAnonymity() || forAdmin){
                vo.setUserName(userMap.get(r.getUserId()).getName());
                vo.setUserIcon(userMap.get(r.getUserId()).getIcon());
                vo.setUserType(userMap.get(r.getUserId()).getType());
                if (r.getTargetUserId() != 0L) {
                    vo.setTargetUserName(userMap.get(r.getTargetUserId()).getName());
                }
            }
            vo.setLiked(bizLiked.contains(r.getId()));
        }

        return PageDTO.of(page, voList);
    }

    @Override
    public ReplyVO getReply(Long id) {
        InteractionReply reply = getById(id);
        if (reply == null) {
            return null;
        }
        Set<Long> userIds = new HashSet<>();
        userIds.add(reply.getUserId());
        // 2.2.查询评论目标，如果评论目标不是匿名，则需要查询出目标回复的用户id
        if (reply.getTargetReplyId() != null && reply.getTargetReplyId() != 0) {
            InteractionReply byId = getById(reply.getTargetReplyId());
            if (!byId.getAnonymity()) {
                userIds.add(byId.getUserId());
            }
        }
        Map<Long, UserDTO> userMap = new HashMap<>(userIds.size());
        if (userIds.size() > 0) {
            List<UserDTO> users = userClient.queryUserByIds(userIds);
            userMap = users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        }
        Set<Long> bizLiked = remarkClient.isBizLiked(Collections.singleton(id));
        ReplyVO vo = BeanUtils.copyBean(reply, ReplyVO.class);
        UserDTO userDTO = userMap.get(reply.getUserId());
        if (userDTO != null) {
            vo.setUserName(userDTO.getName());
            vo.setUserIcon(userDTO.getIcon());
            vo.setUserType(userDTO.getType());
        }
        UserDTO targetUser = userMap.get(reply.getTargetUserId());
        if (targetUser != null) {
            vo.setTargetUserName(targetUser.getName());
        }
        // 4.4.点赞状态
        vo.setLiked(bizLiked.contains(id));
        return vo;
    }

    @Override
    public void hiddenReply(Long id, Boolean hidden) {
        // 1.查询
        InteractionReply old = getById(id);
        if (old == null) {
            return;
        }

        // 2.隐藏回答
        InteractionReply reply = new InteractionReply();
        reply.setId(id);
        reply.setHidden(hidden);
        updateById(reply);

        // 3.隐藏评论，先判断是否是回答，回答才需要隐藏下属评论
        if (old.getAnswerId() != null && old.getAnswerId() != 0) {
            // 3.1.有answerId，说明自己是评论，无需处理
            return;
        }
        // 3.2.没有answerId，说明自己是回答，需要隐藏回答下的评论
        lambdaUpdate()
                .set(InteractionReply::getHidden, hidden)
                .eq(InteractionReply::getAnswerId, id)
                .update();
    }

}
