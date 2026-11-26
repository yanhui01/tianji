package com.tianji.promotion.service;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.promotion.domain.dto.CouponFormDTO;
import com.tianji.promotion.domain.dto.CouponIssueFormDTO;
import com.tianji.promotion.domain.po.Coupon;
import com.baomidou.mybatisplus.extension.service.IService;
import com.tianji.promotion.domain.query.CouponQuery;
import com.tianji.promotion.domain.vo.CouponDetailVO;
import com.tianji.promotion.domain.vo.CouponPageVO;
import com.tianji.promotion.domain.vo.CouponVO;

import javax.validation.Valid;
import java.util.List;

/**
 * <p>
 * 优惠券的规则信息 服务类
 * </p>
 *
 * @author yanhui
 */
public interface ICouponService extends IService<Coupon> {

    void saveCoupon(CouponFormDTO dto);

    PageDTO<CouponPageVO> queryCouponPage(CouponQuery query);

    CouponDetailVO couponById(Long id);

    void pauseIssue(Long id);

    void deleteCoupon(Long id);

    void beginIssue(@Valid CouponIssueFormDTO dto);

    List<CouponVO> queryIssuingCoupon();

    void updateCouponById(@Valid CouponFormDTO dto);

    void beginIssue(int shardIndex, int shardTotal);

    void endIssue(int shardIndex, int shardTotal);
}
