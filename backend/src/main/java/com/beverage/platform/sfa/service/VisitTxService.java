package com.beverage.platform.sfa.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.sfa.entity.StoreCoordinateSubmit;
import com.beverage.platform.sfa.entity.VisitLog;
import com.beverage.platform.sfa.mapper.StoreCoordinateSubmitMapper;
import com.beverage.platform.sfa.mapper.VisitLogMapper;

/**
 * 拜访记录 + 门店首次坐标提报短事务落库：重复幂等键查回既有记录；
 * 独立 Service 保证访问代理生效（严禁同类自调用）；对象存储上传在事务外完成。
 */
@Service
public class VisitTxService {

    private final VisitLogMapper visitLogMapper;
    private final StoreCoordinateSubmitMapper submitMapper;

    public VisitTxService(VisitLogMapper visitLogMapper, StoreCoordinateSubmitMapper submitMapper) {
        this.visitLogMapper = visitLogMapper;
        this.submitMapper = submitMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VisitLog createIfAbsent(VisitLog entity, StoreCoordinateSubmit coordinateSubmit) {
        if (coordinateSubmit != null) {
            StoreCoordinateSubmit existingCoord = submitMapper.selectByIdempotentKey(coordinateSubmit.getIdempotentKey());
            if (existingCoord == null) {
                try {
                    submitMapper.insert(coordinateSubmit);
                } catch (DuplicateKeyException e) {
                    if (submitMapper.selectByIdempotentKey(coordinateSubmit.getIdempotentKey()) == null) {
                        throw e;
                    }
                }
            }
        }
        VisitLog existing = visitLogMapper.selectByIdempotentKey(entity.getIdempotentKey());
        if (existing != null) {
            return existing;
        }
        try {
            visitLogMapper.insert(entity);
            return entity;
        } catch (DuplicateKeyException e) {
            VisitLog dup = visitLogMapper.selectByIdempotentKey(entity.getIdempotentKey());
            if (dup != null) {
                return dup;
            }
            throw e;
        }
    }
}
