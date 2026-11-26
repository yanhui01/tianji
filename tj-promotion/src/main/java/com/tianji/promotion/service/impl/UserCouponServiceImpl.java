package com.tianji.promotion.service.impl;

import cn.hutool.core.bean.copier.CopyOptions;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tianji.common.autoconfigure.mq.RabbitMqHelper;
import com.tianji.common.autoconfigure.redisson.annotations.Lock;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.exceptions.BizIllegalException;
import com.tianji.common.exceptions.DbException;
import com.tianji.common.utils.BeanUtils;
import com.tianji.common.utils.CollUtils;
import com.tianji.common.utils.DateUtils;
import com.tianji.common.utils.UserContext;
import com.tianji.promotion.constants.PromotionConstants;
import com.tianji.promotion.domain.dto.UserCouponDTO;
import com.tianji.promotion.domain.po.Coupon;
import com.tianji.promotion.domain.po.ExchangeCode;
import com.tianji.promotion.domain.po.UserCoupon;
import com.tianji.promotion.domain.query.UserCouponQuery;
import com.tianji.promotion.domain.vo.CouponVO;
import com.tianji.promotion.enums.ExchangeCodeStatus;
import com.tianji.promotion.enums.UserCouponStatus;
import com.tianji.promotion.mapper.CouponMapper;
import com.tianji.promotion.mapper.UserCouponMapper;
import com.tianji.promotion.service.IExchangeCodeService;
import com.tianji.promotion.service.IUserCouponService;
import com.tianji.promotion.strategy.discount.DiscountStrategy;
import com.tianji.promotion.utils.CodeUtil;
import com.tianji.promotion.utils.MyLock;
import com.tianji.promotion.utils.RedisLock;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.AopContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * <p>
 * 用户领取优惠券的记录，是真正使用的优惠券信息 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
public class UserCouponServiceImpl extends ServiceImpl<UserCouponMapper, UserCoupon> implements IUserCouponService {

    private final CouponMapper couponMapper;
    private final IExchangeCodeService codeService;
    private final StringRedisTemplate redisTemplate;
    private final RabbitMqHelper mqHelper;

    @Override
    @Lock(name = "lock:coupon:#{userId}")
    public void receiveCoupon(Long couponId) {
        //1. 查询优惠券信息
        Coupon coupon = queryCouponByCache(couponId);
        if (coupon == null) {
            throw new BizIllegalException("优惠券不存在");
        }
        //2. 校验发放时间
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(coupon.getIssueBeginTime()) || now.isAfter(coupon.getIssueEndTime())) {
            throw new BizIllegalException("优惠券发放时间不在有效期内");
        }
        //3. 校验库存
        if (coupon.getTotalNum() <= 0) {
            throw new BizIllegalException("优惠券库存不足");
        }
        Long userId = UserContext.getUser();
        //4. 检验没人限令数量
        //4.1  查询领取数量
        String key = PromotionConstants.USER_COUPON_CACHE_KEY_PREFIX + couponId;
        Long count = redisTemplate.opsForHash().increment(key, userId.toString(), 1);
        //4.2 校验限领数量
        if (count > coupon.getUserLimit()) {
            throw new BizIllegalException("优惠券数量超出限制");
        }
        //5. 扣减优惠券库存
        redisTemplate.opsForHash().increment(PromotionConstants.COUPON_CACHE_KEY_PREFIX + couponId, "totalNum", -1);
        //6.发送mq消息
        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(userId);
        uc.setCouponId(couponId);
        mqHelper.send(
                MqConstants.Exchange.PROMOTION_EXCHANGE,
                MqConstants.Key.COUPON_RECEIVE,
                uc);
    }

    private Coupon queryCouponByCache(Long couponId) {
        //1.准备key
        String key = PromotionConstants.COUPON_CACHE_KEY_PREFIX + couponId;
        //2.查询
        Map<Object, Object> objMap = redisTemplate.opsForHash().entries(key);
        if (objMap.isEmpty()) {
            return null;
        }
        //3.反序列化
        return BeanUtils.mapToBean(objMap, Coupon.class, false, CopyOptions.create());
    }


    @Transactional
    @Override
    public void extracted(UserCouponDTO uc) {
        //1. 查询优惠券
        Coupon coupon = couponMapper.selectById(uc.getCouponId());
        if (coupon == null) {
            throw new BizIllegalException("优惠券不存在");
        }
        Long userId = uc.getUserId();
        //5. 更新优惠券已经发放数量
        int result = couponMapper.incrIssueNum(coupon.getId());
        if (result == 0) {
            throw new BizIllegalException("优惠券库存不足");
        }
        //6. 新增一个用户券
        saveUserCoupon(userId, coupon);
        //7. 更新兑换码状态
        if (uc.getSerialNum() != null && uc.getSerialNum() > 0) {
            codeService.lambdaUpdate()
                    .set(ExchangeCode::getStatus, ExchangeCodeStatus.USED)
                    .set(ExchangeCode::getUserId, userId)
                    .eq(ExchangeCode::getId, uc.getSerialNum())
                    .update();
        }

    }

    @Override
    @Transactional
    public void exchangeCoupon(String code) {
        //1. 解析兑换码
        long serialNum = CodeUtil.parseCode(code);
        //2. 判断是否兑换
        boolean exchanged = codeService.updateExchangeMark(serialNum, true);
        if (exchanged) {
            throw new BizIllegalException("兑换码已使用");
        }
        try {
            //3. 查询对应优惠券
            Set<String> couponIds = redisTemplate.opsForZSet().rangeByScore(PromotionConstants.COUPON_RANGE_CACHE_KEY_PREFIX,
                    serialNum, serialNum + 5000,
                    0, 1);
            String couponId = couponIds.stream()
                    .findFirst()
                    .orElseThrow(() -> new BizIllegalException("兑换码不存在"));
            //4. 是否过期
            Map<Object, Object> map = redisTemplate.opsForHash()
                    .entries(PromotionConstants.COUPON_CACHE_KEY_PREFIX + couponId);
            String endTime = (String) map.get("issueEndTime");
            if (endTime == null || System.currentTimeMillis() >= Long.parseLong(endTime)) {
                throw new BizIllegalException("兑换码已过期");
            }
            //5. 校验限领数量
            Long userId = UserContext.getUser();
            String key = PromotionConstants.USER_COUPON_CACHE_KEY_PREFIX + couponId;
            Long count = redisTemplate.opsForHash().increment(key, userId.toString(), 1);
            //4.2 校验限领数量
            Object limitObj = map.get("userLimit");
            if (limitObj == null) {
                throw new BizIllegalException("优惠券信息不存在");
            }
            long limit = Long.parseLong(limitObj.toString());
            if (count > limit) {
                throw new BizIllegalException("优惠券数量超出限制");
            }

            //6. 发送mq消息
            UserCouponDTO uc = new UserCouponDTO();
            uc.setUserId(userId);
            uc.setCouponId(Long.valueOf(couponId));
            uc.setSerialNum((int) serialNum);
            mqHelper.send(
                    MqConstants.Exchange.PROMOTION_EXCHANGE,
                    MqConstants.Key.COUPON_RECEIVE,
                    uc);
        } catch (Exception e) {
            // 重置标记 0
            codeService.updateExchangeMark(serialNum, false);
            throw e;
        }
    }

    @Override
    public PageDTO<CouponVO> queryMyCouponPage(UserCouponQuery query) {
        //1.根据当前用户分页查询
        Long userId = UserContext.getUser();
        Page<UserCoupon> page = lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getStatus, query.getStatus())
                .page(query.toMpPageDefaultSortByCreateTimeDesc());
        List<UserCoupon> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        Set<Long> couponIds = records.stream().map(UserCoupon::getCouponId).collect(Collectors.toSet());
        List<Coupon> coupons = couponMapper.selectBatchIds(couponIds);
        List<CouponVO> list = BeanUtils.copyList(coupons, CouponVO.class);
        return PageDTO.of(page, list);
    }

    @Override
    @Transactional
    public void writeOffCoupon(List<Long> userCouponIds) {
        //1.查询用户优惠券
        List<UserCoupon> userCoupons = listByIds(userCouponIds);
        if (CollUtils.isEmpty(userCoupons)) {
            return;
        }
        //2.处理数据
        List<UserCoupon> list = userCoupons.stream()
                // 过滤掉无效数据
                .filter(uc -> {
                    if (uc == null) {
                        return false;
                    }
                    if (uc.getStatus() != UserCouponStatus.UNUSED) {
                        return false;
                    }
                    LocalDateTime now = LocalDateTime.now();
                    return !now.isBefore(uc.getTermBeginTime()) && !now.isAfter(uc.getTermEndTime());
                })
                //组织新数据
                .map(uc -> {
                    UserCoupon c = new UserCoupon();
                    c.setId(uc.getId());
                    c.setStatus(UserCouponStatus.USED);
                    return c;
                }).collect(Collectors.toList());
        //3.更新数据库
        boolean success = updateBatchById(list);
        if (!success) {
            return;
        }
        //4.更新coupon表已用数量
        List<Long> couponIds = userCoupons.stream().map(UserCoupon::getCouponId).collect(Collectors.toList());
        int count = couponMapper.incrUsedNum(couponIds, 1);
        if (count < 1) {
            throw new DbException("优惠券使用失败");
        }


    }

    @Override
    @Transactional
    public void refundCoupon(List<Long> userCouponIds) {
        //1.查询用户优惠券
        List<UserCoupon> userCoupons = listByIds(userCouponIds);
        if (CollUtils.isEmpty(userCoupons)) {
            return;
        }
        //2.处理优惠券信息
        List<UserCoupon> list = userCoupons.stream()
                .filter(uc -> uc != null && uc.getStatus() == UserCouponStatus.USED)
                .map(uc -> {
                    UserCoupon c = new UserCoupon();
                    c.setId(uc.getId());
                    // 3.判断有效期，是否已经过期，如果过期，则状态为 已过期，否则状态为 未使用
                    LocalDateTime now = LocalDateTime.now();
                    UserCouponStatus status = now.isAfter(uc.getTermEndTime()) ?
                            UserCouponStatus.EXPIRED : UserCouponStatus.UNUSED;
                    c.setStatus(status);
                    return c;
                }).collect(Collectors.toList());
        boolean success = updateBatchById(list);
        if (!success) {
            return;
        }
        //4.更新coupon表已用数量
        List<Long> couponIds = userCoupons.stream().map(UserCoupon::getCouponId).collect(Collectors.toList());
        int count = couponMapper.incrUsedNum(couponIds, -1);
        if (count < 1) {
            throw new DbException("优惠券退款失败");
        }
    }

    @Override
    public List<String> queryDiscountRules(List<Long> userCouponIds) {
        //1.查询优惠券信息
        List<Coupon> coupons = baseMapper.queryMyCouponByUserIds(userCouponIds, UserCouponStatus.USED);
        //2.转换规则
        return coupons.stream()
                .map(c -> DiscountStrategy.getDiscount(c.getDiscountType()).getRule(c)
                ).collect(Collectors.toList());
    }

    private void saveUserCoupon(Long userId, Coupon coupon) {
        UserCoupon us = new UserCoupon();
        // 基本信息
        us.setCouponId(coupon.getId());
        us.setUserId(userId);
        //时间信息
        LocalDateTime termBeginTime = coupon.getTermBeginTime();
        LocalDateTime termEndTime = coupon.getTermEndTime();
        if (termBeginTime == null) {
            termBeginTime = LocalDateTime.now();
            termEndTime = termBeginTime.plusDays(coupon.getTermDays());
        }
        us.setTermBeginTime(termBeginTime);
        us.setTermEndTime(termEndTime);
        // 写入数据库
        save(us);
    }
}
