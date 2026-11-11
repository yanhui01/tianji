package com.tianji.promotion.utils;

import com.tianji.common.exceptions.BizIllegalException;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import static com.tianji.promotion.utils.MyLockType.*;


@Component
public class MyLockFactory {
    private final Map<MyLockType, Function<String, RLock>> lockFunctionMap;

    public MyLockFactory(RedissonClient redissonClient) {
        this.lockFunctionMap = new EnumMap<>(MyLockType.class);
        lockFunctionMap.put(RE_ENTRANT_LOCK, redissonClient::getLock);
        lockFunctionMap.put(FAIR_LOCK, redissonClient::getFairLock);
        lockFunctionMap.put(READ_LOCK, name -> redissonClient.getReadWriteLock(name).readLock());
        lockFunctionMap.put(WRITE_LOCK, name -> redissonClient.getReadWriteLock(name).writeLock());
    }

    public RLock getLock(String name, MyLockType lockType) {
        return lockFunctionMap.get(lockType).apply(name);
    }
}
