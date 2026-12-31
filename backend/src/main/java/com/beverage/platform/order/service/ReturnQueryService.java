package com.beverage.platform.order.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.order.dto.GiftDebtVo;
import com.beverage.platform.order.dto.ReturnOrderVo;
import com.beverage.platform.order.entity.ReturnGiftDebt;
import com.beverage.platform.order.entity.ReturnItem;
import com.beverage.platform.order.entity.ReturnOrder;
import com.beverage.platform.order.error.ReturnErrorCode;
import com.beverage.platform.order.mapper.ReturnGiftDebtMapper;
import com.beverage.platform.order.mapper.ReturnItemMapper;
import com.beverage.platform.order.mapper.ReturnOrderMapper;

/** 售后退货单与赠品欠款查询（门店按 StoreContext 校验归属防 IDOR）。 */
@Service
public class ReturnQueryService {

    private final StoreContextProvider storeContextProvider;
    private final ReturnOrderMapper returnOrderMapper;
    private final ReturnItemMapper returnItemMapper;
    private final ReturnGiftDebtMapper returnGiftDebtMapper;

    public ReturnQueryService(StoreContextProvider storeContextProvider, ReturnOrderMapper returnOrderMapper,
                              ReturnItemMapper returnItemMapper, ReturnGiftDebtMapper returnGiftDebtMapper) {
        this.storeContextProvider = storeContextProvider;
        this.returnOrderMapper = returnOrderMapper;
        this.returnItemMapper = returnItemMapper;
        this.returnGiftDebtMapper = returnGiftDebtMapper;
    }

    public ReturnOrderVo detail(Long returnId) {
        ReturnOrder ro = returnOrderMapper.selectById(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        return assemble(ro);
    }

    public ReturnOrderVo storeDetail(Long returnId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        ReturnOrder ro = returnId == null ? null : returnOrderMapper.selectById(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (!ctx.currentStoreId().equals(ro.getStoreId())) {
            throw new BizException(ReturnErrorCode.ACCESS_DENIED);
        }
        return assemble(ro);
    }

    public List<ReturnOrderVo> listStore(String status) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        LambdaQueryWrapper<ReturnOrder> wrapper = new LambdaQueryWrapper<ReturnOrder>()
                .eq(ReturnOrder::getStoreId, ctx.currentStoreId())
                .orderByDesc(ReturnOrder::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(ReturnOrder::getStatus, status.trim());
        }
        return returnOrderMapper.selectList(wrapper).stream().map(this::assemble).toList();
    }

    public List<ReturnOrderVo> listAdmin(String status, Long orderId, Long storeId) {
        LambdaQueryWrapper<ReturnOrder> wrapper = new LambdaQueryWrapper<ReturnOrder>()
                .orderByDesc(ReturnOrder::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(ReturnOrder::getStatus, status.trim());
        }
        if (orderId != null) {
            wrapper.eq(ReturnOrder::getOrderId, orderId);
        }
        if (storeId != null) {
            wrapper.eq(ReturnOrder::getStoreId, storeId);
        }
        return returnOrderMapper.selectList(wrapper).stream().map(this::assemble).toList();
    }

    public List<GiftDebtVo> listGiftDebts(String status, Long orderId, Long storeId) {
        LambdaQueryWrapper<ReturnGiftDebt> wrapper = new LambdaQueryWrapper<ReturnGiftDebt>()
                .orderByDesc(ReturnGiftDebt::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(ReturnGiftDebt::getStatus, status.trim());
        }
        if (orderId != null) {
            wrapper.eq(ReturnGiftDebt::getOrderId, orderId);
        }
        if (storeId != null) {
            wrapper.eq(ReturnGiftDebt::getStoreId, storeId);
        }
        return returnGiftDebtMapper.selectList(wrapper).stream().map(GiftDebtVo::from).toList();
    }

    private ReturnOrderVo assemble(ReturnOrder ro) {
        List<ReturnItem> items = returnItemMapper.selectByReturnId(ro.getId());
        List<ReturnGiftDebt> debts = returnGiftDebtMapper.selectList(new LambdaQueryWrapper<ReturnGiftDebt>()
                .eq(ReturnGiftDebt::getReturnId, ro.getId())
                .orderByAsc(ReturnGiftDebt::getId));
        return ReturnOrderVo.from(ro, items, debts);
    }
}
