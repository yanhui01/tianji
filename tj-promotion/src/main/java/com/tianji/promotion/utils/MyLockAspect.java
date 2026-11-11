package com.tianji.promotion.utils;

import com.tianji.common.exceptions.BizIllegalException;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

@Component
@Aspect
@RequiredArgsConstructor
public class MyLockAspect implements Ordered {
    private final MyLockFactory myLockFactory;
    @Around("@annotation(myLock)")
    public Object tryLock(ProceedingJoinPoint pjp, MyLock myLock) throws Throwable {
        //1.创建对象
        RLock lock = myLockFactory.getLock(myLock.name(), myLock.lockType());
        //2.尝试获取锁
        boolean isLock = myLock.lockStrategy().tryLock(lock, myLock);
        //3 判断是否成功
        if (!isLock) {
            //3.1 获取锁失败 快速结束
            return null;
        }
        //3.2 成功执行业务
        try {
            return pjp.proceed();
        } finally {
            // 释放锁
            lock.unlock();
        }


    }

    @Override
    public int getOrder() {
        return 0;
    }
}
