package com.beverage.platform.payment.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.util.PageUtils;
import com.beverage.platform.payment.dto.PaymentRecordVo;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 后台支付单只读查询（对公转账回单分页列表）；不修改任何支付/订单状态。
 */
@Service
public class PaymentQueryService {

    private final PaymentRecordMapper paymentRecordMapper;
    private final JsonMapper jsonMapper;

    public PaymentQueryService(PaymentRecordMapper paymentRecordMapper, JsonMapper jsonMapper) {
        this.paymentRecordMapper = paymentRecordMapper;
        this.jsonMapper = jsonMapper;
    }

    /**
     * 对公转账支付单分页查询：offlineVerifyStatus 缺省 WAIT_VERIFY（待核销），仅返回 channel=OFFLINE_TRANSFER 的记录。
     */
    public PageResultVo<PaymentRecordVo> pageOfflinePayments(String offlineVerifyStatus, String orderNo,
                                                             String payNo, Integer page, Integer size) {
        String verifyStatus = normalizeVerifyStatus(offlineVerifyStatus);
        int p = PageUtils.normalizePage(page);
        int s = PageUtils.normalizeSize(size);
        LambdaQueryWrapper<PaymentRecord> wrapper = offlineWrapper(verifyStatus, orderNo, payNo);
        Long total = paymentRecordMapper.selectCount(wrapper);
        List<PaymentRecord> rows = paymentRecordMapper.selectList(wrapper
                .orderByDesc(PaymentRecord::getId)
                .last("LIMIT " + PageUtils.offset(p, s) + "," + s));
        List<PaymentRecordVo> records = rows.stream()
                .map(r -> PaymentRecordVo.from(r, jsonMapper))
                .toList();
        return new PageResultVo<>(records, total == null ? 0 : total, p, s);
    }

    private LambdaQueryWrapper<PaymentRecord> offlineWrapper(String offlineVerifyStatus, String orderNo, String payNo) {
        LambdaQueryWrapper<PaymentRecord> wrapper = new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getChannel, PaymentChannel.OFFLINE_TRANSFER.name())
                .eq(PaymentRecord::getOfflineVerifyStatus, offlineVerifyStatus);
        if (orderNo != null && !orderNo.isBlank()) {
            wrapper.like(PaymentRecord::getOrderNo, escapeLike(orderNo.trim()));
        }
        if (payNo != null && !payNo.isBlank()) {
            wrapper.like(PaymentRecord::getPaymentNo, escapeLike(payNo.trim()));
        }
        return wrapper;
    }

    /** 转义 LIKE 通配符，避免单号中的 % / _ / \ 被当作通配模式放大查询范围 */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String normalizeVerifyStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return OfflineVerifyStatus.WAIT_VERIFY.name();
        }
        String trimmed = raw.trim();
        for (OfflineVerifyStatus value : OfflineVerifyStatus.values()) {
            if (value.name().equals(trimmed)) {
                return trimmed;
            }
        }
        throw new BizException(CommonErrorCode.BAD_REQUEST, "offlineVerifyStatus 不合法");
    }
}
