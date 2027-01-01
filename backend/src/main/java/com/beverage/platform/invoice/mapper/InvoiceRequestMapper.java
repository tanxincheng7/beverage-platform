package com.beverage.platform.invoice.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.invoice.entity.InvoiceRequest;

@Mapper
public interface InvoiceRequestMapper extends BaseMapper<InvoiceRequest> {

    @Select("SELECT * FROM biz_invoice_request WHERE idempotent_key = #{key} LIMIT 1")
    InvoiceRequest selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_invoice_request WHERE id = #{id} LIMIT 1 FOR UPDATE")
    InvoiceRequest selectByIdForUpdate(@Param("id") Long id);

    @Update("""
            UPDATE biz_invoice_request
               SET status = #{newStatus}, handle_by = #{operatorId}, handle_time = #{now}, update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int markProcessing(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                       @Param("newStatus") String newStatus, @Param("operatorId") Long operatorId,
                       @Param("now") LocalDateTime now);

    @Update("""
            UPDATE biz_invoice_request
               SET status = #{newStatus}, invoice_no = #{invoiceNo}, invoice_pdf_url = #{invoicePdfUrl},
                   handle_by = #{operatorId}, handle_time = #{now}, update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int markIssued(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                   @Param("newStatus") String newStatus, @Param("invoiceNo") String invoiceNo,
                   @Param("invoicePdfUrl") String invoicePdfUrl, @Param("operatorId") Long operatorId,
                   @Param("now") LocalDateTime now);

    @Update("""
            UPDATE biz_invoice_request
               SET status = #{newStatus}, reject_reason = #{reason},
                   idempotent_key = CONCAT(idempotent_key, ':R', id),
                   handle_by = #{operatorId}, handle_time = #{now}, update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int markRejected(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                     @Param("newStatus") String newStatus, @Param("reason") String reason,
                     @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now);

    /** 财务录入红字发票红冲（ISSUED -> RED_FLUSHED）：写 red_invoice_no、结构化审计文本并释放批量幂等键 */
    @Update("""
            UPDATE biz_invoice_request
               SET status = #{newStatus}, red_invoice_no = #{redInvoiceNo}, reject_reason = #{auditText},
                   idempotent_key = CONCAT(idempotent_key, ':RED', id),
                   handle_by = #{operatorId}, handle_time = #{now}, update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int markRedFlushed(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                       @Param("newStatus") String newStatus, @Param("redInvoiceNo") String redInvoiceNo,
                       @Param("auditText") String auditText, @Param("operatorId") Long operatorId,
                       @Param("now") LocalDateTime now);

    /** 统计仍处于开票中（SUBMITTED/PROCESSING）且引用该抬头的申请数（用于禁止修改/删除在途引用抬头） */
    @Select("""
            SELECT COUNT(*) FROM biz_invoice_request
             WHERE title_id = #{titleId} AND status IN ('SUBMITTED', 'PROCESSING')
            """)
    int countActiveByTitleId(@Param("titleId") Long titleId);
}
