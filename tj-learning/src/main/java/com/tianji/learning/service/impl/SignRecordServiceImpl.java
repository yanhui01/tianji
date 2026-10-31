package com.tianji.learning.service.impl;

import com.alibaba.nacos.common.utils.CollectionUtils;
import com.tianji.common.autoconfigure.mq.RabbitMqHelper;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.exceptions.BizIllegalException;
import com.tianji.common.utils.BooleanUtils;
import com.tianji.common.utils.DateUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.constants.RedisConstants;
import com.tianji.learning.domain.vo.SignRecordVO;
import com.tianji.learning.domain.vo.SignResultVO;
import com.tianji.learning.mq.message.SignInMessage;
import com.tianji.learning.service.ISignRecordService;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.time.CalendarUtils;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SignRecordServiceImpl implements ISignRecordService {

    private final StringRedisTemplate redisTemplate;
    private final RabbitMqHelper mqHelper;

    @Override
    public SignResultVO addSignRecord() {
        // 1.签到
        //1.1 获取当前用户
        Long userId = UserContext.getUser();
        //1.2 获取当前日期
        LocalDate now = LocalDate.now();
        //1.3 拼接key
        String key = RedisConstants.SIGN_RECORD_KEY_PREFIX
                + userId
                + now.format(DateUtils.SIGN_DATE_SUFFIX_FORMATTER);
        //1.4 计算offset
        int offset = now.getDayOfMonth() - 1;
        Boolean exits = redisTemplate.opsForValue().setBit(key, offset, true);
        if (BooleanUtils.isTrue(exits)) {
            throw new BizIllegalException("不允许重复签到");
        }
        // 2.计算连续签到天数
        int signDays = countSignDays(key,now.getDayOfMonth());
        // 3.计算签到得分
        int rewardPoints = 0;
        switch (signDays) {
            case 7:
                rewardPoints = 10;
                break;
            case 14:
                rewardPoints = 20;
                break;
            case 28:
                rewardPoints = 40;
                break;
        }
        // 4.保存积分明细
        mqHelper.send(MqConstants.Exchange.LEARNING_EXCHANGE,
                MqConstants.Key.SIGN_IN ,
                SignInMessage.of(userId, rewardPoints + 1));
        // 5. 封装返回
        SignResultVO vo = new SignResultVO();
        vo.setSignDays(signDays);
        vo.setRewardPoints(rewardPoints);
        return vo;
    }

    @Override
    public List<Byte> getSignRecord() {
        //1. 获取当前用户
        Long userId = UserContext.getUser();
        //2. 获取当前日期
        LocalDate now = LocalDate.now();
        //3. 拼接key
        String key = RedisConstants.SIGN_RECORD_KEY_PREFIX
                + userId
                + now.format(DateUtils.SIGN_DATE_SUFFIX_FORMATTER);
        //4. 获取签到记录

        //获取本月从第一天开始 到今天位置的所有签到记录
        int day = now.getDayOfMonth();
        List<Long> result = redisTemplate.opsForValue().bitField(key,
                BitFieldSubCommands.create().get(BitFieldSubCommands.BitFieldType.unsigned(day))
                        .valueAt(0));
        if (CollectionUtils.isEmpty(result)) {
            return null;
        }
        int num = result.get(0).intValue();
        // 5 创建集合
        List<Byte> list = new ArrayList<>(day);
        for (int i = 0; i < day; i++) {
            list.add((byte) (num >>> i & 1));
        }
        // 反转顺序
        Collections.reverse(list);
        return list;
    }

    private int countSignDays(String key, int len) {
        //1. 获取本月从第一天开始 到今天位置的所有签到记录
        List<Long> result = redisTemplate.opsForValue().bitField(key,
                BitFieldSubCommands.create().get(BitFieldSubCommands.BitFieldType.unsigned(len))
                        .valueAt(0));
        if (CollectionUtils.isEmpty(result)) {
            return 0;
        }
        int num = result.get(0).intValue();
        //2.定义一个计数器
        int count = 0;
        //3.循环与1做与运算，得到一个bit，判断是否为0 为0终止 为1继续
        while((num & 1) == 1) {
            //4.计数器+1
            count++;
            //把数字右移一位 最后以为被舍弃 倒数第二位做最后一位
            num >>>= 1;
        }
        return count;
    }
}
