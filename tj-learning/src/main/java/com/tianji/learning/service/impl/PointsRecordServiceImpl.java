package com.tianji.learning.service.impl;

import com.tianji.common.utils.DateUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.learning.constants.RedisConstants;
import com.tianji.learning.domain.po.PointsRecord;
import com.tianji.learning.domain.vo.PointsStatisticsVO;
import com.tianji.learning.enums.PointsRecordType;
import com.tianji.learning.mapper.PointsRecordMapper;
import com.tianji.learning.service.IPointsRecordService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * <p>
 * 学习积分记录，每个月底清零 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
public class PointsRecordServiceImpl extends ServiceImpl<PointsRecordMapper, PointsRecord> implements IPointsRecordService {

    private final PointsRecordMapper pointsRecordMapper;
    private final StringRedisTemplate redisTemplate;
    @Override
    public void addPointsRecord(Long userId, int points, PointsRecordType type) {
        LocalDateTime now = LocalDateTime.now();
        // 实际入账积分，不要就地改写方法参数 points
        int actualPoints = points;
        int maxPoints = type.getMaxPoints();
        //1.判断当前积分类型是否有上限
        if (maxPoints > 0) {
            //2.有 就需要判断是否超过上限
            //2.1.查询今日已得积分
            LocalDateTime begin = DateUtils.getDayStartTime(now);
            LocalDateTime end = DateUtils.getDayEndTime(now);
            int todayPoints = queryTodayPoints(userId, type, begin, end);
            //2.2判断是否超过上限
            if (todayPoints >= maxPoints) {
                //2.3.超过直接结束
                return;
            }
            //2.4，没有超过 保存积分记录
            if (todayPoints + points > maxPoints) {
                actualPoints = maxPoints - todayPoints;
            }
        }
        //3.没有上限，直接保存积分记录
        PointsRecord p = new PointsRecord()
                .setUserId(userId)
                .setPoints(actualPoints)
                .setType(type);
        save(p);
        //4. 累积积分数据到Redis的zset中
        String key = RedisConstants.POINTS_BOARD_KEY_PREFIX + now.format(DateUtils.POINTS_BOARD_SUFFIX_FORMATTER);
        redisTemplate.opsForZSet().incrementScore(key,userId.toString(),actualPoints);
    }

    @Override
    public List<PointsStatisticsVO> queryMyPointsToday() {
        //1. 获取当前用户
        Long userId = UserContext.getUser();
        //2. 获取日期
        LocalDateTime now = LocalDateTime.now();
        //3. 构建查询条件
        LocalDateTime begin = DateUtils.getDayStartTime(now);
        LocalDateTime end = DateUtils.getDayEndTime(now);
        //4. 查询数据
        List<PointsRecord> list = pointsRecordMapper.queryMyPointsToday(userId, begin, end);
        //5.返回
        List<PointsStatisticsVO> vos = new ArrayList<>(list.size());
        for (PointsRecord p : list) {
            PointsStatisticsVO vo = new PointsStatisticsVO();
            vo.setMaxPoints(p.getType().getMaxPoints());
            vo.setType(p.getType().getDesc());
            vo.setPoints(p.getPoints());
            vos.add(vo);
        }
        return vos;
    }

    private int  queryTodayPoints(Long userId, PointsRecordType type, LocalDateTime begin, LocalDateTime end) {
        Integer todayPoints = pointsRecordMapper.queryTodayPoints(userId, type, begin, end);
        return todayPoints == null ? 0 : todayPoints;
    }
}
