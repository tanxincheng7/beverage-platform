package com.beverage.platform.common.storage;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 门店/业务员端受控文件预览归属校验（纯只读 SQL，不跨业务模块引用内部类）：
 * - store/：仅门店条目的 storefront_url / license_url 所属门店的启用成员可读；
 * - payment/：仅 biz_payment_record / biz_credit_repayment 回单所属门店的启用成员可读；
 * - return/：仅退货单 evidence_images 或退货明细 image_urls 所属门店的启用成员可读；
 * - invoice/：仅开票申请 invoice_pdf_url 所属门店的启用成员可读；
 * - delivery/：仅订单 delivery_proof_url 所属门店的启用成员可读；
 * - sfa/visits/：仅拜访记录 photo_url / original_photo_url 的业务员本人（salesman_id == 当前用户）可读；
 * - 其余前缀或未命中归属记录一律拒绝（由调用方统一返回 403，避免枚举泄露）。
 */
@Service
public class StoreFileOwnershipService {

    private static final String ENABLED_MEMBER_JOIN =
            " JOIN biz_store_member m ON m.store_id = x.store_id AND m.user_id = ? AND m.status = 'ENABLED'";

    private final JdbcTemplate jdbcTemplate;

    public StoreFileOwnershipService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean canAccess(Long userId, String validatedKey) {
        if (userId == null || validatedKey == null) {
            return false;
        }
        if (validatedKey.startsWith("store/")) {
            return canAccessStoreCert(userId, validatedKey);
        }
        if (validatedKey.startsWith("payment/")) {
            return canAccessPaymentReceipt(userId, validatedKey);
        }
        if (validatedKey.startsWith("return/")) {
            return canAccessReturnEvidence(userId, validatedKey);
        }
        if (validatedKey.startsWith("invoice/")) {
            return canAccessInvoicePdf(userId, validatedKey);
        }
        if (validatedKey.startsWith("delivery/")) {
            return canAccessDeliveryProof(userId, validatedKey);
        }
        if (validatedKey.startsWith("sfa/visits/")) {
            return canAccessVisitPhoto(userId, validatedKey);
        }
        return false;
    }

    public static String prefixOf(String validatedKey) {
        int slash = validatedKey.indexOf('/');
        int second = slash >= 0 ? validatedKey.indexOf('/', slash + 1) : -1;
        if (validatedKey.startsWith("sfa/visits/")) {
            return "sfa/visits/";
        }
        return second > 0 ? validatedKey.substring(0, second + 1) : validatedKey;
    }

    private boolean canAccessStoreCert(Long userId, String key) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_store s
                  JOIN biz_store_member m ON m.store_id = s.id AND m.user_id = ? AND m.status = 'ENABLED'
                 WHERE s.deleted = 0 AND (s.storefront_url = ? OR s.license_url = ?)
                """, Integer.class, userId, key, key);
        return count != null && count > 0;
    }

    private boolean canAccessPaymentReceipt(Long userId, String key) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT p.store_id FROM biz_payment_record p
                     WHERE p.receipt_urls IS NOT NULL
                       AND JSON_CONTAINS(p.receipt_urls, JSON_QUOTE(?))
                    UNION
                    SELECT r.store_id FROM biz_credit_repayment r
                     WHERE r.receipt_urls IS NOT NULL
                       AND JSON_CONTAINS(r.receipt_urls, JSON_QUOTE(?))
                ) x
                """ + ENABLED_MEMBER_JOIN, Integer.class, key, key, userId);
        return count != null && count > 0;
    }

    private boolean canAccessReturnEvidence(Long userId, String key) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT ro.store_id FROM biz_return_order ro
                     WHERE ro.deleted = 0 AND ro.evidence_images IS NOT NULL
                       AND JSON_CONTAINS(ro.evidence_images, JSON_QUOTE(?))
                    UNION
                    SELECT ro.store_id FROM biz_return_order ro
                      JOIN biz_return_item ri ON ri.return_id = ro.id
                     WHERE ro.deleted = 0 AND ri.image_urls IS NOT NULL
                       AND JSON_CONTAINS(ri.image_urls, JSON_QUOTE(?))
                ) x
                """ + ENABLED_MEMBER_JOIN, Integer.class, key, key, userId);
        return count != null && count > 0;
    }

    private boolean canAccessInvoicePdf(Long userId, String key) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_invoice_request ir
                  JOIN biz_store_member m ON m.store_id = ir.store_id AND m.user_id = ? AND m.status = 'ENABLED'
                 WHERE ir.invoice_pdf_url = ?
                """, Integer.class, userId, key);
        return count != null && count > 0;
    }

    private boolean canAccessDeliveryProof(Long userId, String key) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_order o
                  JOIN biz_store_member m ON m.store_id = o.store_id AND m.user_id = ? AND m.status = 'ENABLED'
                 WHERE o.deleted = 0 AND o.delivery_proof_url = ?
                """, Integer.class, userId, key);
        return count != null && count > 0;
    }

    private boolean canAccessVisitPhoto(Long userId, String key) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_visit_log
                 WHERE salesman_id = ? AND (photo_url = ? OR original_photo_url = ?)
                """, Integer.class, userId, key, key);
        return count != null && count > 0;
    }
}
