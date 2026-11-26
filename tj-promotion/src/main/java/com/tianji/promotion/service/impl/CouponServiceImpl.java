package com.tianji.promotion.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tianji.api.cache.CategoryCache;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.exceptions.BadRequestException;
import com.tianji.common.utils.*;
import com.tianji.promotion.constants.PromotionConstants;
import com.tianji.promotion.domain.dto.CouponFormDTO;
import com.tianji.promotion.domain.dto.CouponIssueFormDTO;
import com.tianji.promotion.domain.po.Coupon;
import com.tianji.promotion.domain.po.CouponScope;
import com.tianji.promotion.domain.po.UserCoupon;
import com.tianji.promotion.domain.query.CouponQuery;
import com.tianji.promotion.domain.vo.CouponDetailVO;
import com.tianji.promotion.domain.vo.CouponPageVO;
import com.tianji.promotion.domain.vo.CouponScopeVO;
import com.tianji.promotion.domain.vo.CouponVO;
import com.tianji.promotion.enums.CouponStatus;
import com.tianji.promotion.enums.ObtainType;
import com.tianji.promotion.enums.UserCouponStatus;
import com.tianji.promotion.mapper.CouponMapper;
import com.tianji.promotion.service.ICouponScopeService;
import com.tianji.promotion.service.ICouponService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tianji.promotion.service.IExchangeCodeService;
import com.tianji.promotion.service.IUserCouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 优惠券的规则信息 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
public class CouponServiceImpl extends ServiceImpl<CouponMapper, Coupon> implements ICouponService {

    private final ICouponScopeService couponScopeService;
    private final CategoryCache categoryCache;
    private final IExchangeCodeService codeService;
    private final IUserCouponService userCouponService;
    private final StringRedisTemplate redisTemplate;

    @Override
    @Transactional
    public void saveCoupon(CouponFormDTO dto) {
        //1.保存优惠券
        //1.1 转化dto为po
        Coupon coupon = BeanUtils.copyBean(dto, Coupon.class);
        save(coupon);

        if (!dto.getSpecific()) {
            return;
        }
        //2.保存限定范围
        List<Long> scopes = dto.getScopes();
        if (CollUtils.isEmpty(scopes)) {
            throw new BadRequestException("优惠券范围不能为空");
        }
        //2.1 转换po
        Long couponId = coupon.getId();
        List<CouponScope> list = scopes.stream().map(bizId -> new CouponScope()
                .setBizId(bizId).setCouponId(couponId)).collect(Collectors.toList());
        couponScopeService.saveBatch(list);
    }

    @Override
    public PageDTO<CouponPageVO> queryCouponPage(CouponQuery query) {
        //1. 分页查询
        Integer status = query.getStatus();
        Integer type = query.getType();
        String name = query.getName();
        Page<Coupon> page = lambdaQuery()
                .eq(status != null, Coupon::getStatus, status)
                .eq(type != null, Coupon::getDiscountType, type)
                .like(StringUtils.isNotBlank(name), Coupon::getName, name)
                .page(query.toMpPageDefaultSortByCreateTimeDesc());
        //2. 转换vo
        List<Coupon> records = page.getRecords();
        if (CollUtils.isEmpty(records))
            return PageDTO.empty(page);
        List<CouponPageVO> list = BeanUtils.copyList(records, CouponPageVO.class);
        //3. 返回分页数据
        return PageDTO.of(page, list);
    }

    @Override
    public CouponDetailVO couponById(Long id) {
        //1.查询数据
        Coupon coupon = getById(id);
        //2. 转换vo
        CouponDetailVO vo = BeanUtils.copyBean(coupon, CouponDetailVO.class);
        if (vo == null || !coupon.getSpecific()) {
            // 数据不存在，或者没有限定范围，直接结束
            return vo;
        }
        //3. 设置范围
        List<CouponScope> scopes = couponScopeService.lambdaQuery().eq(CouponScope::getCouponId, id).list();
        if (CollUtils.isEmpty(scopes)) {
            return vo;
        }
        ArrayList<CouponScopeVO> list = new ArrayList<>(scopes.size());
        for (CouponScope s : scopes) {
            Long bizId = s.getBizId();
            String name = categoryCache.getNameByLv3Id(bizId);
            list.add(new CouponScopeVO(bizId, name));
        }
        vo.setScopes(list);
        return vo;
    }

    @Override
    @Transactional
    public void pauseIssue(Long id) {
        //1. 查询优惠券
        Coupon coupon = getById(id);
        if (coupon == null) {
            throw new BadRequestException("优惠券不存在");
        }
        CouponStatus status = coupon.getStatus();
        if (status != CouponStatus.UN_ISSUE && status != CouponStatus.ISSUING) {
            // 非待发放或发放中的状态，不能暂停
            return;
        }
        boolean success = lambdaUpdate()
                .set(Coupon::getStatus, CouponStatus.PAUSE)
                .eq(Coupon::getId, id)
                .in(Coupon::getStatus, CouponStatus.UN_ISSUE, CouponStatus.ISSUING)
                .update();
        if (!success) {
            log.error("重复暂停优惠券");
        }
        // 删除缓存
        redisTemplate.delete(PromotionConstants.COUPON_CACHE_KEY_PREFIX + id);
    }

    @Override
    @Transactional
    public void deleteCoupon(Long id) {
        //1. 查询优惠券
        Coupon coupon = getById(id);
        if (coupon == null || coupon.getStatus() != CouponStatus.DRAFT) {
            throw new BadRequestException("优惠券不存在或正在使用");
        }
        boolean success = remove(new LambdaUpdateWrapper<Coupon>()
                .eq(Coupon::getId, id)
                .eq(Coupon::getStatus, CouponStatus.DRAFT));
        if (!success) {
            throw new BadRequestException("优惠券不存在或者优惠券正在使用中");
        }
        //3. 删除优惠券范围
        if (!coupon.getSpecific()) {
            return;
        }
        couponScopeService.remove(new LambdaUpdateWrapper<CouponScope>()
                .eq(CouponScope::getCouponId, id));
    }

    @Override
    @Transactional
    public void beginIssue(CouponIssueFormDTO dto) {
        //1. 查询优惠券
        Coupon coupon = getById(dto.getId());
        //2. 判断优惠券状态 是否是暂停或待发放
        CouponStatus status = coupon.getStatus();
        if (status != CouponStatus.PAUSE && status != CouponStatus.DRAFT) {
            throw new BadRequestException("优惠券不能开始发放");
        }
        //3. 判断是否立刻发放
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime issueBeginTime = dto.getIssueBeginTime();
        boolean isBegin = issueBeginTime == null || !issueBeginTime.isAfter(now);
        //4. 更新优惠券
        //4.1 拷贝属性
        Coupon c = BeanUtils.copyProperties(dto, Coupon.class);
        //4.2 设置状态和发放开始时间
        if (isBegin) {
            c.setStatus(CouponStatus.ISSUING);
            c.setIssueBeginTime(now);
        } else {
            c.setStatus(CouponStatus.UN_ISSUE);
        }
        //5. 写入数据库
        updateById(c);
        if (isBegin) {
            coupon.setIssueBeginTime(c.getIssueBeginTime());
            coupon.setIssueEndTime(c.getIssueEndTime());
            cacheCouponInfo(coupon);
        }

        //6. 判断是否需要生成兑换码  优惠券类型必须是兑换码 状态必须是待发放
        if (coupon.getObtainWay() == ObtainType.ISSUE && status == CouponStatus.DRAFT) {
            coupon.setIssueEndTime(c.getIssueEndTime());
            codeService.generateCodes(coupon);
        }
    }

    private void cacheCouponInfo(Coupon coupon) {
        //1.组装数据
        Map<String,String> map = new HashMap<>();
        map.put("issueBeginTime", String.valueOf(DateUtils.toEpochMilli(coupon.getIssueBeginTime())));
        map.put("issueEndTime", String.valueOf(DateUtils.toEpochMilli(coupon.getIssueEndTime())));
        map.put("userLimit", String.valueOf(coupon.getUserLimit()));
        map.put("totalNum", String.valueOf(coupon.getTotalNum()));
        //2.写入缓存
        redisTemplate.opsForHash().putAll(PromotionConstants.COUPON_CACHE_KEY_PREFIX + coupon.getId(),map);
    }

    @Override
    public List<CouponVO> queryIssuingCoupon() {
        //1. 查询发放中的优惠券列表
        List<Coupon> coupons = lambdaQuery()
                .eq(Coupon::getStatus, CouponStatus.ISSUING)
                .eq(Coupon::getObtainWay, ObtainType.PUBLIC)
                .list();
        if (CollUtils.isEmpty(coupons)) {
            return CollUtils.emptyList();
        }
        //2. 查询已领取的优惠券信息
        List<Long> coupIds = coupons.stream().map(Coupon::getId).collect(Collectors.toList());
        //2.1 查询当前用户已领取的优惠券信息
        List<UserCoupon> userCoupons = userCouponService.lambdaQuery()
                .eq(UserCoupon::getUserId, UserContext.getUser())
                .in(UserCoupon::getCouponId, coupIds)
                .list();
        //2.2 查询当前用户已领取的优惠券信息
        Map<Long, Long> issuedMap = userCoupons.stream()
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        //2.3 查询当前用户已领取且未使用的优惠券信息
        Map<Long, Long> unusedMap = userCoupons.stream()
                .filter(u -> u.getStatus() == UserCouponStatus.UNUSED)
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        //3. 封装vo
        List<CouponVO> list = new ArrayList<>(coupons.size());
        for (Coupon c : coupons) {
            CouponVO vo = BeanUtils.copyBean(c, CouponVO.class);
            list.add(vo);
            //是否可以领取 没有被领完 和 没有达到用户领取限制
            vo.setAvailable(
                    c.getIssueNum() < c.getTotalNum()
                    && issuedMap.getOrDefault(c.getId(), 0L) < c.getUserLimit());
            //是否可以使用 已领取且未使用 > 0
            vo.setReceived(unusedMap.getOrDefault(c.getId(), 0L) > 0);
        }
        return list;
    }

    @Override
    public void updateCouponById(CouponFormDTO dto) {
        //1. 拷贝属性
        Coupon coupon = BeanUtils.copyBean(dto, Coupon.class);
        updateById(coupon);
        //2. 删除优惠券范围
        Long couponId = coupon.getId();
        couponScopeService.remove(new LambdaQueryWrapper<CouponScope>()
                .eq(CouponScope::getCouponId, couponId));
        //3. 不限定范围直接直接
        if (!coupon.getSpecific()){
            return;
        }
        //4 校验并报错新范围
        List<Long> scopes = dto.getScopes();
        if (CollUtils.isEmpty(scopes)) {
            throw new BadRequestException("优惠券范围不能为空");
        }
        List<CouponScope> list = scopes.stream()
                .map(bizId -> new CouponScope().setBizId(bizId).setCouponId(couponId))
                .collect(Collectors.toList());
        couponScopeService.saveBatch(list);

    }

    @Override
    public void beginIssue(int shardIndex, int shardTotal) {
        //1. 获取当前时间
        LocalDateTime now = LocalDateTime.now();
        //2. 查询待发放的优惠券
        List<Coupon> coupons = lambdaQuery()
                .eq(Coupon::getStatus, CouponStatus.UN_ISSUE)
                .le(Coupon::getIssueBeginTime, now)
                .apply("MOD(id, {0}) = {1}", shardTotal, shardIndex)
                .list();
        //3. 检验优惠券
        if (CollUtils.isEmpty(coupons)) {
            return;
        }
        //4. 更新优惠券状态
        List<Long> ids = coupons.stream().map(Coupon::getId).collect(Collectors.toList());
        lambdaUpdate()
                .set(Coupon::getStatus, CouponStatus.ISSUING)
                .in(Coupon::getId, ids)
                .eq(Coupon::getStatus, CouponStatus.UN_ISSUE)
                .update();
        //5. 缓存优惠券信息
        for (Coupon coupon : coupons) {
            cacheCouponInfo(coupon);
        }
    }

    @Override
    public void endIssue(int shardIndex, int shardTotal) {
        LocalDateTime now = LocalDateTime.now();
        //1. 查"发放中 + 结束时间已到"的券
        List<Coupon> coupons = lambdaQuery()
                .eq(Coupon::getStatus, CouponStatus.ISSUING)
                .le(Coupon::getIssueEndTime, now)
                .apply("MOD(id, {0}) = {1}", shardTotal, shardIndex)
                .list();
        if (CollUtils.isEmpty(coupons)) {
            return;
        }
        //2. 改状态为发放结束
        List<Long> ids = coupons.stream().map(Coupon::getId).collect(Collectors.toList());
        lambdaUpdate()
                .set(Coupon::getStatus, CouponStatus.FINISHED)
                .in(Coupon::getId, ids)
                .eq(Coupon::getStatus, CouponStatus.ISSUING)
                .update();
        for (Long id : ids) {
            redisTemplate.delete(PromotionConstants.COUPON_CACHE_KEY_PREFIX + id);
        }
    }
}
