package com.tianji.promotion.service.impl;

import com.tianji.api.dto.promotion.CouponDiscountDTO;
import com.tianji.api.dto.promotion.OrderCouponDTO;
import com.tianji.api.dto.promotion.OrderCourseDTO;
import com.tianji.common.utils.CollUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.promotion.domain.po.Coupon;
import com.tianji.promotion.domain.po.CouponScope;
import com.tianji.promotion.enums.UserCouponStatus;
import com.tianji.promotion.mapper.UserCouponMapper;
import com.tianji.promotion.service.ICouponScopeService;
import com.tianji.promotion.service.IDiscountService;
import com.tianji.promotion.strategy.discount.Discount;
import com.tianji.promotion.strategy.discount.DiscountStrategy;
import com.tianji.promotion.utils.PermuteUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DiscountServiceImpl implements IDiscountService {
    private final UserCouponMapper userCouponMapper;
    private final ICouponScopeService couponScopeService;
    private final Executor discountSolutionExecutor;

    @Override
    public List<CouponDiscountDTO> findDiscountSolution(List<OrderCourseDTO> orderCourses) {
        //1.查询我的可用优惠券
        List<Coupon> coupons = userCouponMapper.queryMyCoupons(UserContext.getUser());
        if (CollUtils.isEmpty(coupons)) {
            return CollUtils.emptyList();
        }
        //2.初筛
        //2.1.计算订单总价
        int totalAmount = orderCourses.stream().mapToInt(OrderCourseDTO::getPrice).sum();
        //2.2 筛选
        List<Coupon> couponList = coupons.stream()
                .filter(c -> DiscountStrategy.getDiscount(c.getDiscountType()).canUse(totalAmount, c))
                .collect(Collectors.toList());
        if (CollUtils.isEmpty(couponList)) return CollUtils.emptyList();
        //3.排列组合出所有方案
        //3.1.细筛(找出每个优惠券可用的课程，判断课程总价是否达到优惠券的使用条件)
        Map<Coupon, List<OrderCourseDTO>> couponMap = findAvailableCoupon(couponList, orderCourses);
        if (CollUtils.isEmpty(couponMap)) {
            return CollUtils.emptyList();
        }
        //3.2.排列组合
        couponList = new ArrayList<>(couponMap.keySet());
        List<List<Coupon>> solutions = PermuteUtil.permute(couponList);
        //3.3.添加单券方案
        for (Coupon c : couponList) {
            solutions.add(List.of(c));

        }
        //4.计算方案的优惠明细
        List<CouponDiscountDTO> list = Collections.synchronizedList(new ArrayList<>(solutions.size()));
        //4.1 定义闭锁
        CountDownLatch latch = new CountDownLatch(solutions.size());
        for (List<Coupon> solution : solutions) {
            //4.2 异步计算
            CompletableFuture.supplyAsync(
                    ()->calculateSolutionDiscount(solution, couponMap, orderCourses),
            discountSolutionExecutor
            ).thenAccept(dto ->{
                        list.add(dto);
                        latch.countDown();

                    });
        }
        //4.3 等待所有异步任务完成
        try {
            latch.await(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            log.error("等待优惠券计算超时:{}",e.getMessage());
            throw new RuntimeException(e);
        }
        //5.筛出最优解
        return findBestSolution(list);
    }

    @Override
    public CouponDiscountDTO queryDiscountDetailByOrder(OrderCouponDTO orderCouponDTO) {
        //1.查询用户优惠券
        List<Long> userCouponIds = orderCouponDTO.getUserCouponIds();
        List<Coupon> coupons = userCouponMapper.queryMyCouponByUserIds(userCouponIds, UserCouponStatus.UNUSED);
        if (CollUtils.isEmpty(coupons)) return null;
        //2.查询优惠券可用课程
        Map<Coupon, List<OrderCourseDTO>> availableCoupon = findAvailableCoupon(coupons, orderCouponDTO.getCourseList());
        return calculateSolutionDiscount(coupons, availableCoupon, orderCouponDTO.getCourseList());
    }

    private List<CouponDiscountDTO> findBestSolution(List<CouponDiscountDTO> list) {
        //1. 准备map记录最优解
        Map<String, CouponDiscountDTO> moreDiscountMap = new HashMap<>();
        Map<Integer, CouponDiscountDTO> lessDiscountMap = new HashMap<>();
        //2. 遍历筛选最优解
        for (CouponDiscountDTO solution : list) {
            // 计算当前方案的id组合
            String ids = solution.getIds().stream().sorted(Long::compare).map(String::valueOf).collect(Collectors.joining(","));
            // 比较用券相同时,优惠金额是否最大
            CouponDiscountDTO best = moreDiscountMap.get(ids);
            if (best != null && best.getDiscountAmount() >= solution.getDiscountAmount()){
                // 优惠金额更少，跳过
                continue;
            }
            // 比较金额相同时,用券数量是否最少
            best = lessDiscountMap.get(solution.getDiscountAmount());
            int size = solution.getIds().size();
            if (size > 1 && best != null && best.getIds().size() <= solution.getIds().size()){
                // 用券数量更多，跳过
                continue;
            }
            // 更新最优解
            moreDiscountMap.put(ids, solution);
            lessDiscountMap.put(solution.getDiscountAmount(), solution);
        }
        //3. 求交集
        Collection<CouponDiscountDTO> bestSolution = CollUtils.intersection(moreDiscountMap.values(), lessDiscountMap.values());
        // 排序返回
        return bestSolution.stream().sorted(Comparator.comparing(CouponDiscountDTO::getDiscountAmount).reversed())
                .collect(Collectors.toList());
    }

    private CouponDiscountDTO calculateSolutionDiscount(
            List<Coupon> solution, Map<Coupon, List<OrderCourseDTO>> couponMap, List<OrderCourseDTO> courses) {
        //1.初始化DTO
        CouponDiscountDTO dto = new CouponDiscountDTO();
        //2.初始化折扣明细
        Map<Long, Integer> detailMap = courses.stream().collect(Collectors.toMap(OrderCourseDTO::getId, oc -> 0));
        dto.setDiscountDetail(detailMap);
        //3.计算折扣
        for (Coupon coupon : solution) {
            //3.1.获取优惠券限定范围对应的课程 (课程原价 - 折扣明细)
            List<OrderCourseDTO> availableCourses = couponMap.get(coupon);
            //3.2.计算总价
            int totalAmount = availableCourses.stream()
                    .mapToInt(oc -> oc.getPrice() - detailMap.get(oc.getId())).sum();
            //3.3. 判断是否可用
            Discount discount = DiscountStrategy.getDiscount(coupon.getDiscountType());
            if (!discount.canUse(totalAmount, coupon)) {
                continue;
            }
            //3.4. 计算优惠金额
            int discountAmount = discount.calculateDiscount(totalAmount, coupon);
            //3.5 计算优惠明细
            calculateDiscountDetails(availableCourses, totalAmount, discountAmount, detailMap);
            // 更新dto
            dto.getIds().add(coupon.getCreater());
            dto.getRules().add(discount.getRule(coupon));
            dto.setDiscountAmount(dto.getDiscountAmount() + discountAmount);

        }
        return dto;

    }

    private void calculateDiscountDetails(List<OrderCourseDTO> courses, int totalAmount, int discountAmount,
                                          Map<Long, Integer> detailMap) {
        int times = 0;
        int remainDiscount = discountAmount;
        for (OrderCourseDTO course : courses) {
            // 更新课程已计算的数量
            times++;
            int discount;
            if (times == courses.size()) {
                // 是最后一个课程 总折扣金额 - 之前所有商品的折扣金额之和
                discount = remainDiscount;
            } else {
                // 计算优惠明细（课程总价的比例,乘以总的折扣)
                discount = discountAmount * course.getPrice() / totalAmount;
                remainDiscount -= discount;
            }
            // 更新折扣明细
            detailMap.put(course.getId(), detailMap.get(course.getId()) + discount);

        }
    }

    private Map<Coupon, List<OrderCourseDTO>> findAvailableCoupon
            (List<Coupon> coupons, List<OrderCourseDTO> orderCourses) {

        Map<Coupon, List<OrderCourseDTO>> map = new HashMap<>(coupons.size());
        for (Coupon coupon : coupons) {
            //1. 找出优惠券的可用课程
            List<OrderCourseDTO> availableCourses = orderCourses;
            if (coupon.getSpecific()) {
                // 查询可用范围
                List<CouponScope> scopes = couponScopeService.lambdaQuery().eq(CouponScope::getCouponId, coupon.getId()).list();
                // 获取范围的对应id
                Set<Long> scopeIds = scopes.stream().map(CouponScope::getBizId).collect(Collectors.toSet());
                // 筛选课程
                availableCourses = orderCourses.stream().filter(c -> scopeIds.contains(c.getCateId())).collect(Collectors.toList());
            }
            if (CollUtils.isEmpty(availableCourses)) {
                // 无可用课程，跳过
                continue;
            }
            //2. 计算课程总价
            int totalAmount = availableCourses.stream().mapToInt(OrderCourseDTO::getPrice).sum();
            //3. 判断是否可用
            Discount discount = DiscountStrategy.getDiscount(coupon.getDiscountType());
            if (discount.canUse(totalAmount, coupon)) {
                map.put(coupon, availableCourses);
            }
        }
        return map;
    }
}
