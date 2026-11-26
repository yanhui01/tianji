package com.tianji.promotion.handler;

import com.tianji.promotion.service.impl.CouponServiceImpl;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
public class PromotionTaskHandler {
    private final CouponServiceImpl couponService;

    @XxlJob("couponIssueJobHandler")
    public void timedDistribution() {
        couponService.beginIssue(XxlJobHelper.getShardIndex(), XxlJobHelper.getShardTotal());
    }
    @XxlJob("endIssueJob")
    public void timedEndIssue() {
        couponService.endIssue(XxlJobHelper.getShardIndex(), XxlJobHelper.getShardTotal());
    }
}
