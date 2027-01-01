package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.CreditRepaymentNotify;
import com.beverage.platform.common.spi.CreditRepaymentSpi;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.entity.RefundRecord;
import com.beverage.platform.payment.mapper.NotifyLogMapper;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.mapper.RefundRecordMapper;
import com.beverage.platform.payment.service.CreditRepaymentRouter;
import com.beverage.platform.payment.service.PaymentNotifyTxService;
import com.beverage.platform.payment.service.RefundTxService;

/**
 * CreditRepaymentSpi（biz_type = CREDIT_REPAY 回调路由）缺失时 fail-closed 抛 COMMON_400_003，
 * 严禁静默调用订单 markPaid 或推进支付单/通知日志状态。
 */
class PaymentSpiAbsenceUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void creditRepaymentRouterFailsClosedWhenSpiMissing() {
        ObjectProvider<CreditRepaymentSpi> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        CreditRepaymentRouter router = new CreditRepaymentRouter(provider);
        CreditRepaymentNotify notify = new CreditRepaymentNotify(1L, "PAY1", "PAY1", "TXN1", "WECHAT_JSAPI",
                new BigDecimal("10.00"), 9001L, 9301L);
        BizException ex = assertThrows(BizException.class, () -> router.route(notify));
        assertEquals("COMMON_400_003", ex.getErrorCode().code());
    }

    @Test
    @SuppressWarnings("unchecked")
    void creditRepaymentRouterRoutesToSpiWhenPresent() {
        ObjectProvider<CreditRepaymentSpi> provider = mock(ObjectProvider.class);
        CreditRepaymentSpi spi = mock(CreditRepaymentSpi.class);
        when(provider.getIfAvailable()).thenReturn(spi);
        CreditRepaymentRouter router = new CreditRepaymentRouter(provider);
        CreditRepaymentNotify notify = new CreditRepaymentNotify(1L, "PAY1", "PAY1", "TXN1", "WECHAT_JSAPI",
                new BigDecimal("10.00"), 9001L, 9301L);
        router.route(notify);
        verify(spi).onRepaymentSuccess(notify);
    }

    @Test
    @SuppressWarnings("unchecked")
    void creditRepaySettlementFailsClosedWithoutTouchingOrderOrLog() {
        PaymentRecordMapper paymentRecordMapper = mock(PaymentRecordMapper.class);
        RefundRecordMapper refundRecordMapper = mock(RefundRecordMapper.class);
        NotifyLogMapper notifyLogMapper = mock(NotifyLogMapper.class);
        OrderPaymentFacade orderPaymentFacade = mock(OrderPaymentFacade.class);
        ObjectProvider<CreditRepaymentSpi> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        PaymentRecord payment = new PaymentRecord();
        payment.setId(1L);
        payment.setPaymentNo("PAY-CREDIT-1");
        payment.setOrderId(9001L);
        payment.setStoreId(9301L);
        payment.setBizType("CREDIT_REPAY");
        payment.setChannel("WECHAT_JSAPI");
        payment.setAmount(new BigDecimal("10.00"));
        payment.setStatus("PAYING");
        when(paymentRecordMapper.selectById(1L)).thenReturn(payment);
        when(paymentRecordMapper.casPaid(anyLong(), any(), any())).thenReturn(1);

        PaymentNotifyTxService service = new PaymentNotifyTxService(paymentRecordMapper, refundRecordMapper,
                notifyLogMapper, orderPaymentFacade, new CreditRepaymentRouter(provider), mock(RefundTxService.class),
                mock(ObjectProvider.class));

        BizException ex = assertThrows(BizException.class, () -> service.settlePaymentSuccess(77L, 1L,
                "WECHAT_JSAPI", "TXN-CREDIT-1", new BigDecimal("10.00"), LocalDateTime.now()));
        assertEquals("COMMON_400_003", ex.getErrorCode().code());
        verifyNoInteractions(orderPaymentFacade);
        verify(notifyLogMapper, never()).markSuccess(anyLong(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void creditRepaySettlementRoutesToCreditSpiAndNeverCallsOrderMarkPaid() {
        PaymentRecordMapper paymentRecordMapper = mock(PaymentRecordMapper.class);
        RefundRecordMapper refundRecordMapper = mock(RefundRecordMapper.class);
        NotifyLogMapper notifyLogMapper = mock(NotifyLogMapper.class);
        OrderPaymentFacade orderPaymentFacade = mock(OrderPaymentFacade.class);
        ObjectProvider<CreditRepaymentSpi> provider = mock(ObjectProvider.class);
        CreditRepaymentSpi spi = mock(CreditRepaymentSpi.class);
        when(provider.getIfAvailable()).thenReturn(spi);

        PaymentRecord payment = new PaymentRecord();
        payment.setId(2L);
        payment.setPaymentNo("PAY-CREDIT-2");
        payment.setOrderId(9002L);
        payment.setStoreId(9301L);
        payment.setBizType("CREDIT_REPAY");
        payment.setChannel("ALIPAY_APP");
        payment.setAmount(new BigDecimal("12.50"));
        payment.setStatus("PAYING");
        when(paymentRecordMapper.selectById(2L)).thenReturn(payment);
        when(paymentRecordMapper.casPaid(anyLong(), any(), any())).thenReturn(1);

        PaymentNotifyTxService service = new PaymentNotifyTxService(paymentRecordMapper, refundRecordMapper,
                notifyLogMapper, orderPaymentFacade, new CreditRepaymentRouter(provider), mock(RefundTxService.class),
                mock(ObjectProvider.class));

        var result = service.settlePaymentSuccess(88L, 2L, "ALIPAY_APP", "TXN-CREDIT-2",
                new BigDecimal("12.50"), LocalDateTime.now());
        assertEquals(PaymentNotifyTxService.SettleResult.PROCESSED, result);
        ArgumentCaptor<CreditRepaymentNotify> captor = ArgumentCaptor.forClass(CreditRepaymentNotify.class);
        verify(spi).onRepaymentSuccess(captor.capture());
        assertEquals(2L, captor.getValue().paymentId());
        assertEquals("TXN-CREDIT-2", captor.getValue().transactionId());
        assertEquals(0, new BigDecimal("12.50").compareTo(captor.getValue().amount()));
        verify(orderPaymentFacade, never()).markPaid(any(), any(), any(), any());
        verify(notifyLogMapper).markSuccess(anyLong(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void duplicatePaymentOnWaitPayOrderEnqueuesOutboxRefundAndReturnsLatePaid() {
        PaymentRecordMapper paymentRecordMapper = mock(PaymentRecordMapper.class);
        RefundRecordMapper refundRecordMapper = mock(RefundRecordMapper.class);
        NotifyLogMapper notifyLogMapper = mock(NotifyLogMapper.class);
        OrderPaymentFacade orderPaymentFacade = mock(OrderPaymentFacade.class);
        RefundTxService refundTxService = mock(RefundTxService.class);
        ObjectProvider<CreditRepaymentSpi> provider = mock(ObjectProvider.class);

        PaymentRecord payment = new PaymentRecord();
        payment.setId(3L);
        payment.setPaymentNo("PAY-DUP-1");
        payment.setOrderId(9003L);
        payment.setStoreId(9301L);
        payment.setBizType("ORDER");
        payment.setChannel("WECHAT_JSAPI");
        payment.setAmount(new BigDecimal("10.00"));
        payment.setStatus("PAYING");
        PaymentRecord other = new PaymentRecord();
        other.setId(4L);
        other.setPaymentNo("PAY-OTHER-SUCCESS");
        other.setOrderId(9003L);
        other.setStatus("SUCCESS");
        RefundRecord outbox = new RefundRecord();
        outbox.setId(56L);
        outbox.setPaymentId(3L);
        outbox.setOutRefundNo("PAY-DUP-1:late");
        outbox.setStatus("PENDING");

        when(paymentRecordMapper.selectById(3L)).thenReturn(payment);
        when(paymentRecordMapper.casPaid(anyLong(), any(), any())).thenReturn(1);
        when(orderPaymentFacade.lockOrderForPayment(9003L)).thenReturn(snapshot("WAIT_PAY"));
        when(paymentRecordMapper.selectOtherSuccessByOrder(9003L, 3L)).thenReturn(other);
        when(refundTxService.ensureLatePaymentRefund(payment)).thenReturn(outbox);

        PaymentNotifyTxService service = new PaymentNotifyTxService(paymentRecordMapper, refundRecordMapper,
                notifyLogMapper, orderPaymentFacade, new CreditRepaymentRouter(provider), refundTxService,
                mock(ObjectProvider.class));

        PaymentNotifyTxService.SettleResult result = service.settlePaymentSuccess(99L, 3L, "WECHAT_JSAPI",
                "TXN-DUP", new BigDecimal("10.00"), LocalDateTime.now());
        assertEquals(PaymentNotifyTxService.SettleResult.LATE_PAID, result);
        verify(refundTxService).ensureLatePaymentRefund(payment);
        verify(orderPaymentFacade, never()).markPaid(any(), any(), any(), any());
        verify(notifyLogMapper).markSuccess(anyLong(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void lateOrSecondSuccessfulPaymentEnqueuesOutboxRefundAndReturnsLatePaid() {
        PaymentRecordMapper paymentRecordMapper = mock(PaymentRecordMapper.class);
        RefundRecordMapper refundRecordMapper = mock(RefundRecordMapper.class);
        NotifyLogMapper notifyLogMapper = mock(NotifyLogMapper.class);
        OrderPaymentFacade orderPaymentFacade = mock(OrderPaymentFacade.class);
        RefundTxService refundTxService = mock(RefundTxService.class);
        ObjectProvider<CreditRepaymentSpi> provider = mock(ObjectProvider.class);

        PaymentRecord payment = new PaymentRecord();
        payment.setId(3L);
        payment.setPaymentNo("PAY-DUP-1");
        payment.setOrderId(9003L);
        payment.setStoreId(9301L);
        payment.setBizType("ORDER");
        payment.setChannel("WECHAT_JSAPI");
        payment.setAmount(new BigDecimal("10.00"));
        payment.setStatus("PAYING");
        RefundRecord outbox = new RefundRecord();
        outbox.setId(55L);
        outbox.setPaymentId(3L);
        outbox.setOutRefundNo("PAY-DUP-1:late");
        outbox.setStatus("PENDING");

        when(paymentRecordMapper.selectById(3L)).thenReturn(payment);
        when(paymentRecordMapper.casPaid(anyLong(), any(), any())).thenReturn(1);
        when(orderPaymentFacade.lockOrderForPayment(9003L)).thenReturn(snapshot("PAID_WAIT_PICK"));
        when(refundTxService.ensureLatePaymentRefund(payment)).thenReturn(outbox);

        PaymentNotifyTxService service = new PaymentNotifyTxService(paymentRecordMapper, refundRecordMapper,
                notifyLogMapper, orderPaymentFacade, new CreditRepaymentRouter(provider), refundTxService,
                mock(ObjectProvider.class));

        PaymentNotifyTxService.SettleResult result = service.settlePaymentSuccess(99L, 3L, "WECHAT_JSAPI",
                "TXN-DUP", new BigDecimal("10.00"), LocalDateTime.now());
        assertEquals(PaymentNotifyTxService.SettleResult.LATE_PAID, result);
        verify(refundTxService).ensureLatePaymentRefund(payment);
        verify(paymentRecordMapper, never()).selectOtherSuccessByOrder(anyLong(), anyLong());
        verify(orderPaymentFacade, never()).markPaid(any(), any(), any(), any());
        verify(notifyLogMapper).markSuccess(anyLong(), any());
    }

    private static OrderPaymentSnapshot snapshot(String status) {
        return new OrderPaymentSnapshot(9003L, "ORD-9003", 9301L, status, "CASH", "WECHAT_JSAPI",
                "NOT_REQUIRED", new BigDecimal("10.00"), new BigDecimal("0.00"), new BigDecimal("10.00"),
                new BigDecimal("0.00"), null);
    }
}
