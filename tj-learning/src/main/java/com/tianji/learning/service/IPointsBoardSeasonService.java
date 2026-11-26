package com.tianji.learning.service;

import com.tianji.learning.domain.po.PointsBoardSeason;
import com.baomidou.mybatisplus.extension.service.IService;

import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author yanhui
 */
public interface IPointsBoardSeasonService extends IService<PointsBoardSeason> {

    Integer getSeasonByTime(LocalDateTime time);

    List<PointsBoardSeason> getList();
}
