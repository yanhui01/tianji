package com.tianji.promotion.controller;

import com.tianji.common.domain.dto.PageDTO;
import com.tianji.promotion.domain.dto.CouponFormDTO;
import com.tianji.promotion.domain.dto.CouponIssueFormDTO;
import com.tianji.promotion.domain.query.CouponQuery;
import com.tianji.promotion.domain.vo.CouponDetailVO;
import com.tianji.promotion.domain.vo.CouponPageVO;
import com.tianji.promotion.domain.vo.CouponVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;
import com.tianji.promotion.service.ICouponService;
import com.tianji.promotion.domain.po.Coupon;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * <p>
 * 优惠券的规则信息 控制器
 * </p>
 *
 * @author yanhui
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/coupons")
@Api(tags = "优惠券相关接口")
public class CouponController {

    private final ICouponService couponService;

    @PostMapping
    @ApiOperation("新增优惠券接口")
    public void saveCoupon(@RequestBody @Valid CouponFormDTO dto) {
        couponService.saveCoupon(dto);
    }

    @GetMapping("/page")
    @ApiOperation("分页查询优惠券接口")
    public PageDTO<CouponPageVO> queryCouponPage(CouponQuery query) {
        return couponService.queryCouponPage(query);
    }

    @PutMapping("/{id}")
    @ApiOperation("修改优惠券接口")
    public void updateCouponById(@RequestBody @Valid CouponFormDTO dto) {
        couponService.updateCouponById(dto);
    }

    @GetMapping("/{id}")
    @ApiOperation("根据id查询优惠券接口")
    public CouponDetailVO couponById(@PathVariable("id") Long id) {
        return couponService.couponById(id);
    }

    @ApiOperation("暂停发放优惠券接口")
    @PutMapping("/{id}/pause")
    public void pauseIssue(@PathVariable("id") Long id){
        couponService.pauseIssue(id);
    }

    @ApiOperation("删除优惠券接口")
    @DeleteMapping("/{id}")
    public void deleteCoupon(@PathVariable("id") Long id){
        couponService.deleteCoupon(id);
    }

    @PutMapping("/{id}/issue")
    @ApiOperation("发放优惠券接口")
    public void beginIssue(@RequestBody @Valid CouponIssueFormDTO dto){
        couponService.beginIssue(dto);
    }


    @GetMapping("/list")
    @ApiOperation("查询优惠券列表接口")
    public List<CouponVO> queryIssuingCoupon() {
        return couponService.queryIssuingCoupon();
    }

}
