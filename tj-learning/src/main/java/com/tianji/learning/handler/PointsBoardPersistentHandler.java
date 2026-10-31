package com.tianji.learning.handler;

import com.tianji.common.constants.MqConstants;
import com.tianji.common.utils.CollUtils;
import com.tianji.common.utils.DateUtils;
import com.tianji.learning.constants.RedisConstants;
import com.tianji.learning.domain.po.PointsBoard;
import com.tianji.learning.service.IPointsBoardSeasonService;
import com.tianji.learning.service.IPointsBoardService;
import com.tianji.learning.utils.TableInfoContext;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class PointsBoardPersistentHandler {
    private final IPointsBoardService pointsBoardService;
    private final IPointsBoardSeasonService seasonService;
    private final StringRedisTemplate redisTemplate;

    @XxlJob("createTableJob")
    public void createPointsBoardTableOfLastSeason() {
        //1. 获取上月时间
        LocalDateTime time = LocalDateTime.now().minusMonths(1);
        //2. 查询赛季id
        Integer season = seasonService.getSeasonByTime(time);
        if (season == null) {
            // 赛季不存在
            return;
        }
        //3. 创建表
        pointsBoardService.createPointsBoardTable(season);
    }

    @XxlJob("savePointsBoard2D")
    public void savePointsBoard2D() {
        //1. 获取上月时间
        LocalDateTime time = LocalDateTime.now().minusMonths(1);
        //2. 计算动态表名称
        //2.1 查询赛季信息
        Integer season = seasonService.getSeasonByTime(time);
        //2.2 存入ThreadLocal
        TableInfoContext.setInfo("points_board_" + season);
        //3. 查询榜单数据
        //3.1 拼接key
        String key = RedisConstants.POINTS_BOARD_KEY_PREFIX + time.format(DateUtils.POINTS_BOARD_SUFFIX_FORMATTER);
        //3.2 查询数据
        int index = XxlJobHelper.getShardIndex();
        int total = XxlJobHelper.getShardTotal();
        int pageNo = index +  1;
        int pageSize = 1000;
        while (true) {
            List<PointsBoard> pointsBoards = pointsBoardService.queryCurrentBoardList(key, pageNo, pageSize);
            if (CollUtils.isEmpty(pointsBoards)) {
                break;
            }
            //4. 持久化到数据库
            //4,1 把排名写入id
            pointsBoards.forEach(board -> {
                board.setId(board.getRank().longValue());
                board.setRank(null);
            });
            //4.2 持久化
            pointsBoardService.saveBatch(pointsBoards);
            //5. 翻页
            pageNo+=total;
        }
        TableInfoContext.removeInfo();
    }
    @XxlJob("clearPointsBoardFromRedis")
    public void clearPointsBoardFromRedis() {
        //1. 获取上月时间
        LocalDateTime time = LocalDateTime.now().minusMonths(1);
        //2. 拼接key
        String key = RedisConstants.POINTS_BOARD_KEY_PREFIX + time.format(DateUtils.POINTS_BOARD_SUFFIX_FORMATTER);
        //3. 删除key
        redisTemplate.unlink(key);
    }
}
