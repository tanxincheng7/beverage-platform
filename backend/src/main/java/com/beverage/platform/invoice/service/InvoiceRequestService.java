package com.beverage.platform.invoice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.InvoiceRequestStatus;
import com.beverage.platform.common.enums.InvoiceTitleType;
import com.beverage.platform.common.enums.InvoiceType;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.ObjectStorageSpi;
import com.beverage.platform.invoice.dto.InvoiceRequestCreateRequest;
import com.beverage.platform.invoice.dto.InvoiceRequestVo;
import com.beverage.platform.invoice.entity.InvoiceRequest;
import com.beverage.platform.invoice.entity.InvoiceRequestOrder;
import com.beverage.platform.invoice.entity.InvoiceTitle;
import com.beverage.platform.invoice.error.InvoiceErrorCode;
import com.beverage.platform.invoice.mapper.InvoiceRequestMapper;
import com.beverage.platform.invoice.mapper.InvoiceRequestOrderMapper;
import com.beverage.platform.invoice.mapper.InvoiceTitleMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 开票申请：后端按订单 total_amount - refunded_amount 重算可开票金额；biz_invoice_request_order(order_id UNIQUE)
 * 防并发/重复开票；财务 PROCESSING -> ISSUED（PDF 上传在事务外）或 REJECTED（删除关联释放订单）。
 */
@Service
public class InvoiceRequestService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Logger log = LoggerFactory.getLogger(InvoiceRequestService.class);
    private static final Set<String> ELIGIBLE_STATUSES = InvoiceOrderAmountGuard.ELIGIBLE_STATUSES;
    private static final int MAX_PDF_BYTES = 10 * 1024 * 1024;

    private final InvoiceRequestMapper requestMapper;
    private final InvoiceRequestOrderMapper requestOrderMapper;
    private final InvoiceTitleMapper titleMapper;
    private final InvoiceTxService invoiceTxService;
    private final InvoiceOrderAmountGuard orderAmountGuard;
    private final ObjectStorageSpi objectStorage;
    private final JsonMapper jsonMapper;
    private final JdbcTemplate jdbcTemplate;

    public InvoiceRequestService(InvoiceRequestMapper requestMapper, InvoiceRequestOrderMapper requestOrderMapper,
                                 InvoiceTitleMapper titleMapper, InvoiceTxService invoiceTxService,
                                 InvoiceOrderAmountGuard orderAmountGuard, ObjectStorageSpi objectStorage,
                                 JsonMapper jsonMapper, JdbcTemplate jdbcTemplate) {
        this.requestMapper = requestMapper;
        this.requestOrderMapper = requestOrderMapper;
        this.titleMapper = titleMapper;
        this.invoiceTxService = invoiceTxService;
        this.orderAmountGuard = orderAmountGuard;
        this.objectStorage = objectStorage;
        this.jsonMapper = jsonMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceRequestVo submit(Long userId, Long storeId, InvoiceRequestCreateRequest request) {
        if (request == null || request.titleId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "titleId 不能为空");
        }
        InvoiceType invoiceTypeEnum;
        String rawInvoiceType = request.invoiceType() == null ? InvoiceType.NORMAL.name()
                : request.invoiceType().trim().toUpperCase();
        try {
            invoiceTypeEnum = InvoiceType.valueOf(rawInvoiceType);
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "invoiceType 仅支持 NORMAL/SPECIAL");
        }
        String invoiceType = invoiceTypeEnum.name();
        InvoiceTitle title = titleMapper.selectById(request.titleId());
        if (title == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND);
        }
        if (!storeId.equals(title.getStoreId())) {
            throw new BizException(AuthErrorCode.NO_PERMISSION, "无权使用其他门店发票抬头");
        }
        if (InvoiceType.SPECIAL.name().equals(invoiceType)) {
            if (!InvoiceTitleType.ENTERPRISE.name().equals(title.getTitleType()) || isBlank(title.getTaxNo())
                    || isBlank(title.getBankName()) || isBlank(title.getBankAccount())
                    || isBlank(title.getAddress()) || isBlank(title.getPhone())) {
                throw new BizException(InvoiceErrorCode.TITLE_OR_AMOUNT_INVALID, "专票抬头须为企业且税号/开户行/账号/地址/电话完整");
            }
        }
        if (request.orderIds() == null || request.orderIds().isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "orderIds 不能为空");
        }
        List<Long> orderIds = new ArrayList<>(new LinkedHashSet<>(request.orderIds()));
        if (orderIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "orderIds 含空值");
        }
        orderIds.sort(Long::compareTo);

        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        List<InvoiceRequestOrder> links = new ArrayList<>();
        for (Long orderId : orderIds) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT id, store_id, status, total_amount, refunded_amount FROM biz_order "
                            + "WHERE id = ? AND deleted = 0", orderId);
            if (rows.isEmpty()) {
                throw new BizException(AuthErrorCode.NO_PERMISSION, "订单不存在或不属于当前门店");
            }
            Map<String, Object> row = rows.get(0);
            long orderStoreId = ((Number) row.get("store_id")).longValue();
            if (orderStoreId != storeId) {
                throw new BizException(AuthErrorCode.NO_PERMISSION, "跨门店选单禁止");
            }
            String status = String.valueOf(row.get("status"));
            if (!ELIGIBLE_STATUSES.contains(status)) {
                throw new BizException(InvoiceErrorCode.TITLE_OR_AMOUNT_INVALID, "订单未支付/已出库或状态不允许开票");
            }
            orderAmountGuard.ensureNoInflightReturn(orderId);
            BigDecimal totalAmount = (BigDecimal) row.get("total_amount");
            BigDecimal refunded = row.get("refunded_amount") == null
                    ? BigDecimal.ZERO : (BigDecimal) row.get("refunded_amount");
            BigDecimal invoiced = scale(totalAmount).subtract(scale(refunded));
            if (invoiced.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BizException(InvoiceErrorCode.TITLE_OR_AMOUNT_INVALID, "订单可开票金额必须大于 0");
            }
            total = total.add(invoiced);
            InvoiceRequestOrder link = new InvoiceRequestOrder();
            link.setId(IdWorker.getId());
            link.setOrderId(orderId);
            link.setStoreId(storeId);
            link.setInvoicedAmount(invoiced);
            links.add(link);
        }
        total = total.setScale(2, RoundingMode.HALF_UP);

        long id = IdWorker.getId();
        String requestNo = "INV" + id;
        String idempotentKey = "invoice:" + orderIdsHash(orderIds);
        InvoiceRequest req = new InvoiceRequest();
        req.setId(id);
        req.setRequestNo(requestNo);
        req.setUserId(userId);
        req.setStoreId(storeId);
        req.setTitleId(title.getId());
        req.setTitleSnapshot(titleSnapshotJson(title));
        req.setOrderIds(jsonMapper.writeValueAsString(orderIds));
        req.setTotalAmount(total);
        req.setInvoiceType(invoiceType);
        req.setStatus(InvoiceRequestStatus.SUBMITTED.name());
        req.setRemark(request.remark() == null ? null : trimToNull(request.remark()));
        req.setIdempotentKey(idempotentKey);
        try {
            requestMapper.insert(req);
            for (InvoiceRequestOrder link : links) {
                link.setRequestId(id);
                requestOrderMapper.insert(link);
            }
        } catch (DuplicateKeyException e) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        return InvoiceServiceImplSupport.toVo(requestMapper.selectById(id), jsonMapper);
    }

    public List<InvoiceRequestVo> listStore(Long storeId, String status) {
        LambdaQueryWrapper<InvoiceRequest> wrapper = new LambdaQueryWrapper<InvoiceRequest>()
                .eq(InvoiceRequest::getStoreId, storeId);
        if (!isBlank(status)) {
            wrapper.eq(InvoiceRequest::getStatus, status.trim());
        }
        wrapper.orderByDesc(InvoiceRequest::getId);
        return requestMapper.selectList(wrapper).stream()
                .map(r -> InvoiceServiceImplSupport.toVo(r, jsonMapper)).toList();
    }

    public InvoiceRequestVo getStore(Long storeId, Long id) {
        InvoiceRequest req = id == null ? null : requestMapper.selectById(id);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        if (!storeId.equals(req.getStoreId())) {
            throw new BizException(AuthErrorCode.NO_PERMISSION, "无权访问其他门店开票申请");
        }
        return InvoiceServiceImplSupport.toVo(req, jsonMapper);
    }

    public List<InvoiceRequestVo> listAdmin(String status, Long storeId) {
        LambdaQueryWrapper<InvoiceRequest> wrapper = new LambdaQueryWrapper<>();
        if (!isBlank(status)) {
            wrapper.eq(InvoiceRequest::getStatus, status.trim());
        }
        if (storeId != null) {
            wrapper.eq(InvoiceRequest::getStoreId, storeId);
        }
        wrapper.orderByDesc(InvoiceRequest::getId);
        return requestMapper.selectList(wrapper).stream()
                .map(r -> InvoiceServiceImplSupport.toVo(r, jsonMapper)).toList();
    }

    public InvoiceRequestVo getAdmin(Long id) {
        InvoiceRequest req = id == null ? null : requestMapper.selectById(id);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        return InvoiceServiceImplSupport.toVo(req, jsonMapper);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceRequestVo process(Long operatorId, Long id) {
        InvoiceRequest req = id == null ? null : requestMapper.selectByIdForUpdate(id);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        if (InvoiceRequestStatus.REJECTED.name().equals(req.getStatus())
                || InvoiceRequestStatus.ISSUED.name().equals(req.getStatus())
                || InvoiceRequestStatus.RED_FLUSHED.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        orderAmountGuard.ensureStillInvoiceable(req);
        if (InvoiceRequestStatus.PROCESSING.name().equals(req.getStatus())) {
            return InvoiceServiceImplSupport.toVo(req, jsonMapper);
        }
        if (!InvoiceRequestStatus.SUBMITTED.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        int affected = requestMapper.markProcessing(req.getId(), InvoiceRequestStatus.SUBMITTED.name(),
                InvoiceRequestStatus.PROCESSING.name(), operatorId, LocalDateTime.now(ZONE));
        if (affected != 1) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        return InvoiceServiceImplSupport.toVo(requestMapper.selectById(req.getId()), jsonMapper);
    }

    /** 对象存储上传必须在数据库事务之外；状态落库由独立短事务条件更新 */
    public InvoiceRequestVo issue(Long operatorId, Long id, String invoiceNo, String fileName,
                                  String contentType, byte[] pdfBytes) {
        String no = trimToNull(invoiceNo);
        if (no == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "invoiceNo 不能为空");
        }
        if (no.length() > 64) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "invoiceNo 不能超过 64 字符");
        }
        InvoiceRequest req = id == null ? null : requestMapper.selectById(id);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        if (!InvoiceRequestStatus.PROCESSING.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        validatePdf(contentType, pdfBytes);
        String pdfKey = "invoice/" + id + "/" + UUID.randomUUID().toString().replace("-", "") + ".pdf";
        objectStorage.putObject(pdfKey, pdfBytes, "application/pdf");
        try {
            return invoiceTxService.markIssued(id, no, pdfKey, operatorId);
        } catch (DuplicateKeyException e) {
            safeDelete(pdfKey);
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                    "蓝字发票号码已被使用，不得重复开票");
        } catch (RuntimeException ex) {
            // 落库失败（如并发退货导致 409/状态已变化）：立即清理刚上传的孤儿 PDF，删除异常仅 WARN 不覆盖原业务异常
            safeDelete(pdfKey);
            throw ex;
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceRequestVo reject(Long operatorId, Long id, String reason) {
        String trimmed = trimToNull(reason);
        if (trimmed == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "驳回原因必填");
        }
        InvoiceRequest req = id == null ? null : requestMapper.selectByIdForUpdate(id);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        if (InvoiceRequestStatus.REJECTED.name().equals(req.getStatus())
                || InvoiceRequestStatus.ISSUED.name().equals(req.getStatus())
                || InvoiceRequestStatus.RED_FLUSHED.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        if (!InvoiceRequestStatus.SUBMITTED.name().equals(req.getStatus())
                && !InvoiceRequestStatus.PROCESSING.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        int affected = requestMapper.markRejected(req.getId(), req.getStatus(),
                InvoiceRequestStatus.REJECTED.name(), trimmed, operatorId, LocalDateTime.now(ZONE));
        if (affected != 1) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        requestOrderMapper.deleteByRequestId(req.getId());
        return InvoiceServiceImplSupport.toVo(requestMapper.selectById(req.getId()), jsonMapper);
    }

    /**
     * 财务录入红字发票红冲已开票（ISSUED）申请：CAS ISSUED -> RED_FLUSHED，同事务删除关联行释放订单占用，
     * handle_by/handle_time 记录操作人/时间，reject_reason 存结构化红冲审计文本（红字发票号+原因）；
     * 重复红冲或非 ISSUED 状态一律 409 INVOICE_409_001。已开蓝票必须真实红冲后才允许退货/重新开票，杜绝虚开。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceRequestVo redFlush(Long operatorId, Long id, String redInvoiceNo, String reason) {
        String no = trimToNull(redInvoiceNo);
        if (no == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "redInvoiceNo 不能为空");
        }
        if (no.length() > 64) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "redInvoiceNo 不能超过 64 字符");
        }
        String trimmedReason = trimToNull(reason);
        if (trimmedReason == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "红冲原因必填");
        }
        if (trimmedReason.length() > 255) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "红冲原因不能超过 255 字符");
        }
        InvoiceRequest req = id == null ? null : requestMapper.selectByIdForUpdate(id);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        if (!InvoiceRequestStatus.ISSUED.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                    "仅已开票（ISSUED）的申请可录入红字发票红冲");
        }
        String auditText = truncate("RED_FLUSH redInvoiceNo=" + no + " reason=" + trimmedReason, 255);
        int affected;
        try {
            affected = requestMapper.markRedFlushed(req.getId(), InvoiceRequestStatus.ISSUED.name(),
                    InvoiceRequestStatus.RED_FLUSHED.name(), no, auditText, operatorId, LocalDateTime.now(ZONE));
        } catch (DuplicateKeyException e) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID, "红字发票号码已被使用，不得重复红冲");
        }
        if (affected != 1) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        requestOrderMapper.deleteByRequestId(req.getId());
        log.info("invoice red flush audit requestId={} originalInvoiceNo={} redInvoiceNo={} operatorId={}",
                req.getId(), req.getInvoiceNo(), no, operatorId);
        return InvoiceServiceImplSupport.toVo(requestMapper.selectById(req.getId()), jsonMapper);
    }

    private static void validatePdf(String contentType, byte[] pdfBytes) {
        if (pdfBytes == null || pdfBytes.length == 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "发票 PDF 文件不能为空");
        }
        if (pdfBytes.length > MAX_PDF_BYTES) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "发票 PDF 文件不能超过 10MB");
        }
        String ct = contentType == null ? "" : contentType.trim().toLowerCase();
        if (!ct.startsWith("application/pdf")) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "仅允许上传 PDF 文件");
        }
        byte[] magic = "%PDF-".getBytes(StandardCharsets.US_ASCII);
        if (pdfBytes.length < magic.length) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "文件内容不是合法的 PDF");
        }
        for (int i = 0; i < magic.length; i++) {
            if (pdfBytes[i] != magic[i]) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "文件内容不是合法的 PDF");
            }
        }
    }

    private static String orderIdsHash(List<Long> sortedOrderIds) {
        String joined = sortedOrderIds.stream().map(String::valueOf).reduce("", (a, b) -> a.isEmpty() ? b : a + "," + b);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(joined.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR);
        }
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }

    /** 提交申请时对抬头完整信息做 JSON 快照，后续抬头修改/删除不影响已提交申请的开票依据 */
    private String titleSnapshotJson(InvoiceTitle title) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("titleType", title.getTitleType());
        snapshot.put("titleName", title.getTitleName());
        snapshot.put("taxNo", title.getTaxNo());
        snapshot.put("bankName", title.getBankName());
        snapshot.put("bankAccount", title.getBankAccount());
        snapshot.put("address", title.getAddress());
        snapshot.put("phone", title.getPhone());
        snapshot.put("email", title.getEmail());
        return jsonMapper.writeValueAsString(snapshot);
    }

    /** 清理孤儿 PDF：删除失败仅 WARN，绝不覆盖原始业务异常 */
    private void safeDelete(String key) {
        try {
            objectStorage.deleteObject(key);
        } catch (RuntimeException e) {
            log.warn("delete orphan invoice pdf failed key={} error={}", key, e.getMessage());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
