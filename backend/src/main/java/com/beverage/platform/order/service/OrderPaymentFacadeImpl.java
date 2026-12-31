package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreLastOrderUpdater;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;
import com.beverage.platform.order.mapper.OrderMapper;

/**
 * 订单支付状态回写 Facade 实现（供 Task 1.5 payment 回调调用）。
 */
@Service
public class OrderPaymentFacadeImpl implements OrderPaymentFacade {

    private final OrderMapper orderMapper;
    private final StoreLastOrderUpdater storeLastOrderUpdater;

    public OrderPaymentFacadeImpl(OrderMapper orderMapper, StoreLastOrderUpdater storeLastOrderUpdater) {
        this.orderMapper = orderMapper;
        this.storeLastOrderUpdater = storeLastOrderUpdater;
    }

    @Override
    public OrderPaymentSnapshot getOrderForPayment(Long orderId) {
        return toSnapshot(requireOrder(orderId));
    }

    @Override
    @Transactional
    public OrderPaymentSnapshot lockOrderForPayment(Long orderId) {
        Order order = orderId == null ? null : orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return toSnapshot(order);
    }

    private OrderPaymentSnapshot toSnapshot(Order o) {
        return new OrderPaymentSnapshot(o.getId(), o.getOrderNo(), o.getStoreId(), o.getStatus(),
                o.getSettlementType(), o.getPayChannel(), o.getOfflineVerifyStatus(), o.getGoodsAmount(),
                o.getFreightAmount(), o.getTotalAmount(), o.getPaidAmount(), o.getLockExpireTime());
    }

    @Override
    @Transactional
    public void markPaid(Long orderId, String payChannel, BigDecimal paidAmount, String thirdTxnNo) {
        Order order = requireOrder(orderId);
        PaymentChannel channel;
        try {
            channel = PaymentChannel.valueOf(payChannel == null ? "" : payChannel.trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "payChannel 不合法");
        }
        if (channel == PaymentChannel.OFFLINE_TRANSFER) {
            throw new BizException(OrderErrorCode.ORDER_TYPE_UNSUPPORTED, "线下对公转账仅支持回单核销，禁止通过支付回调置为已支付");
        }
        if (!OrderStatus.WAIT_PAY.name().equals(order.getStatus())) {
            // 已受理过的重复回调幂等返回（同渠道同金额且已进入后续已支付状态）
            if (channel.name().equals(order.getPayChannel()) && paidAmount != null
                    && order.getPaidAmount() != null
                    && paidAmount.setScale(2, RoundingMode.HALF_UP).compareTo(order.getPaidAmount()) == 0
                    && OrderStatus.PAID_WAIT_PICK.name().equals(order.getStatus())) {
                return;
            }
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (paidAmount == null || paidAmount.compareTo(order.getTotalAmount()) != 0) {
            throw new BizException(OrderErrorCode.PRICE_CHANGED, "支付金额与订单应付金额不一致");
        }
        LocalDateTime now = LocalDateTime.now();
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.WAIT_PAY.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.PAID_WAIT_PICK.name())
                .set(Order::getPayChannel, channel.name())
                .set(Order::getPaidAmount, order.getTotalAmount())
                .set(Order::getPayTime, now)
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        storeLastOrderUpdater.updateLastOrderAt(order.getStoreId(), now);
    }

    @Override
    @Transactional
    public void markOfflineVerifying(Long orderId) {
        Order order = requireOrder(orderId);
        if (!OrderStatus.WAIT_PAY.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())) {
            throw new BizException(OrderErrorCode.ORDER_TYPE_UNSUPPORTED, "仅线下对公转账订单支持回单核销");
        }
        if (OfflineVerifyStatus.WAIT_VERIFY.name().equals(order.getOfflineVerifyStatus())) {
            return;
        }
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.WAIT_PAY.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getOfflineVerifyStatus, OfflineVerifyStatus.WAIT_VERIFY.name())
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
    }

    @Override
    @Transactional
    public void markOfflineVerified(Long orderId, Long operatorId) {
        Order order = requireOrder(orderId);
        if (OrderStatus.PAID_WAIT_PICK.name().equals(order.getStatus())
                && OfflineVerifyStatus.VERIFIED.name().equals(order.getOfflineVerifyStatus())) {
            return;
        }
        if (!OrderStatus.WAIT_PAY.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())) {
            throw new BizException(OrderErrorCode.ORDER_TYPE_UNSUPPORTED, "仅线下对公转账订单支持回单核销");
        }
        if (!OfflineVerifyStatus.WAIT_VERIFY.name().equals(order.getOfflineVerifyStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单未处于待财务核销状态");
        }
        LocalDateTime now = LocalDateTime.now();
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.WAIT_PAY.name())
                .eq(Order::getOfflineVerifyStatus, OfflineVerifyStatus.WAIT_VERIFY.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.PAID_WAIT_PICK.name())
                .set(Order::getOfflineVerifyStatus, OfflineVerifyStatus.VERIFIED.name())
                .set(Order::getOfflineVerifyTime, now)
                .set(Order::getOfflineVerifyBy, operatorId)
                .set(Order::getPayTime, now)
                .set(Order::getPaidAmount, order.getTotalAmount())
                .set(Order::getUpdateBy, operatorId)
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        storeLastOrderUpdater.updateLastOrderAt(order.getStoreId(), now);
    }

    @Override
    @Transactional
    public void markRefundCompleted(Long orderId, BigDecimal refundAmount) {
        Order order = requireOrder(orderId);
        if (OrderStatus.REFUNDED.name().equals(order.getStatus())) {
            return;
        }
        if (!OrderStatus.REFUNDING.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "refundAmount 不合法");
        }
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.REFUNDING.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.REFUNDED.name())
                .set(Order::getRefundedAmount, refundAmount.setScale(2, RoundingMode.HALF_UP))
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
    }

    @Override
    @Transactional
    public void markOfflineRejected(Long orderId) {
        Order order = requireOrder(orderId);
        if (!OrderStatus.WAIT_PAY.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())) {
            throw new BizException(OrderErrorCode.ORDER_TYPE_UNSUPPORTED, "仅线下对公转账订单支持回单核销");
        }
        if (!OfflineVerifyStatus.WAIT_VERIFY.name().equals(order.getOfflineVerifyStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单未处于待财务核销状态");
        }
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.WAIT_PAY.name())
                .eq(Order::getOfflineVerifyStatus, OfflineVerifyStatus.WAIT_VERIFY.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getOfflineVerifyStatus, OfflineVerifyStatus.REJECTED.name())
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
    }

    @Override
    @Transactional
    public void bindCreditBill(Long orderId, Long billId, String billMonth) {
        if (billId == null || billMonth == null || billMonth.isBlank()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "账单信息不完整");
        }
        Order order = requireOrder(orderId);
        if (order.getBillId() != null) {
            if (order.getBillId().equals(billId) && billMonth.equals(order.getBillMonth())) {
                return;
            }
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单已关联其他账单");
        }
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getVersion, order.getVersion())
                .isNull(Order::getBillId)
                .set(Order::getBillId, billId)
                .set(Order::getBillMonth, billMonth)
                .setSql("version = version + 1"));
        if (affected != 1) {
            Order latest = requireOrder(orderId);
            if (!billId.equals(latest.getBillId()) || !billMonth.equals(latest.getBillMonth())) {
                throw new BizException(OrderErrorCode.STATUS_INVALID);
            }
        }
    }

    private Order requireOrder(Long orderId) {
        Order order = orderId == null ? null : orderMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return order;
    }
}
