package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * 冒烟项 2：真实 Docker mysql-test（MySQL 8.4）上 Flyway 完整执行 V1__init.sql，
 * 47 张业务表 + flyway_schema_history 全部建表成功，种子数据与关键唯一键存在。
 */
class FlywayMigrationIntegrationTest extends BaseIntegrationTest {

    private static final List<String> EXPECTED_BUSINESS_TABLES = List.of(
            // 系统与权限（7）
            "sys_user", "sys_role", "sys_permission", "sys_user_role", "sys_role_permission",
            "sys_config", "biz_notify_log",
            // 门店与主子账号（4，含 V2 客户审计表）
            "biz_store", "biz_store_member", "biz_handover_log", "biz_customer_audit_log",
            // 商品价格与库存（15）
            "biz_category", "biz_product_spu", "biz_product_sku", "biz_sku_area_rule",
            "biz_sku_store_price", "biz_sku_tier_region_price", "biz_sku_ladder_price",
            "biz_store_favorite", "biz_promo_gift_rule", "biz_warehouse", "biz_warehouse_coverage",
            "biz_warehouse_stock", "biz_stock_log", "biz_stock_transfer", "biz_freight_template",
            // 订单售后支付（8）
            "biz_order", "biz_order_item", "biz_return_order", "biz_return_item",
            "biz_return_gift_deduct", "biz_return_gift_debt", "biz_payment_record", "biz_refund_record",
            // 赊销与预存款（7）
            "biz_credit_account", "biz_credit_bill", "biz_credit_bill_order", "biz_credit_ledger",
            "biz_credit_repayment", "biz_prepay_account", "biz_prepay_ledger",
            // 分销、外勤、发票（8）
            "biz_dist_relation", "biz_dist_commission_rule", "biz_dist_commission_ledger",
            "biz_commission_account", "biz_commission_withdraw", "biz_visit_log",
            "biz_invoice_title", "biz_invoice_request",
            // V9 Task 2.4 增量（2）
            "biz_store_coordinate_submit", "biz_invoice_request_order");

    @Test
    void flywayHistoryContainsSuccessfulV1AndV2() {
        Integer countV1 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1", Integer.class);
        assertEquals(1, countV1, "flyway_schema_history 应存在成功的 V1 记录");
        Integer countV2 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND success = 1", Integer.class);
        assertEquals(1, countV2, "flyway_schema_history 应存在成功的 V2 记录");
        Integer countV3 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '3' AND success = 1", Integer.class);
        assertEquals(1, countV3, "flyway_schema_history 应存在成功的 V3 记录");
        Integer countV4 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '4' AND success = 1", Integer.class);
        assertEquals(1, countV4, "flyway_schema_history 应存在成功的 V4 记录");
        Integer countV5 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '5' AND success = 1", Integer.class);
        assertEquals(1, countV5, "flyway_schema_history 应存在成功的 V5 记录");
        Integer countV6 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '6' AND success = 1", Integer.class);
        assertEquals(1, countV6, "flyway_schema_history 应存在成功的 V6 记录");
        Integer countV7 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '7' AND success = 1", Integer.class);
        assertEquals(1, countV7, "flyway_schema_history 应存在成功的 V7 记录");
        Integer countV8 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '8' AND success = 1", Integer.class);
        assertEquals(1, countV8, "flyway_schema_history 应存在成功的 V8 记录");
        Integer countV9 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '9' AND success = 1", Integer.class);
        assertEquals(1, countV9, "flyway_schema_history 应存在成功的 V9 记录");
        Integer countV10 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '10' AND success = 1", Integer.class);
        assertEquals(1, countV10, "flyway_schema_history 应存在成功的 V10 记录");
        Integer countV11 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '11' AND success = 1", Integer.class);
        assertEquals(1, countV11, "flyway_schema_history 应存在成功的 V11 记录");
    }

    @Test
    void v10DistRelationAncestorPathWidenedTo2048() {
        Integer widened = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_dist_relation'
                   AND column_name = 'ancestor_path' AND data_type = 'varchar'
                   AND character_maximum_length = 2048 AND is_nullable = 'NO'
                """, Integer.class);
        assertEquals(1, widened, "V10 biz_dist_relation.ancestor_path 必须为 VARCHAR(2048) NOT NULL");
    }

    @Test
    void v11InvoiceHardeningColumnsAndUniqueKeysExist() {
        Integer snapshotCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request'
                   AND column_name = 'title_snapshot' AND data_type = 'json' AND is_nullable = 'YES'
                """, Integer.class);
        assertEquals(1, snapshotCol, "V11 biz_invoice_request.title_snapshot JSON NULL 缺失");
        Integer redCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request'
                   AND column_name = 'red_invoice_no' AND data_type = 'varchar'
                   AND character_maximum_length = 64 AND is_nullable = 'YES'
                """, Integer.class);
        assertEquals(1, redCol, "V11 biz_invoice_request.red_invoice_no VARCHAR(64) NULL 缺失");
        Integer invoiceNoUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request'
                   AND index_name = 'uk_invoice_no' AND column_name = 'invoice_no' AND non_unique = 0
                """, Integer.class);
        assertEquals(1, invoiceNoUnique, "V11 biz_invoice_request.invoice_no 唯一约束缺失");
        Integer redInvoiceNoUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request'
                   AND index_name = 'uk_red_invoice_no' AND column_name = 'red_invoice_no' AND non_unique = 0
                """, Integer.class);
        assertEquals(1, redInvoiceNoUnique, "V11 biz_invoice_request.red_invoice_no 唯一约束缺失");
    }

    @Test
    void v9SfaInvoiceTablesColumnsAndUniqueKeysExist() {
        Integer coordCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_store_coordinate_submit'
                   AND column_name IN ('store_id', 'salesman_id', 'lng', 'lat', 'status', 'idempotent_key')
                """, Integer.class);
        assertEquals(6, coordCols, "V9 biz_store_coordinate_submit 列缺失");
        Integer coordUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_store_coordinate_submit'
                   AND index_name = 'uk_store_coord_idempotent' AND non_unique = 0
                """, Integer.class);
        assertEquals(1, coordUnique, "V9 biz_store_coordinate_submit 幂等唯一键缺失");
        Integer linkCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request_order'
                   AND column_name IN ('request_id', 'order_id', 'store_id', 'invoiced_amount')
                """, Integer.class);
        assertEquals(4, linkCols, "V9 biz_invoice_request_order 列缺失");
        Integer orderUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request_order'
                   AND index_name = 'uk_invoice_request_order' AND non_unique = 0
                """, Integer.class);
        assertEquals(1, orderUnique, "V9 biz_invoice_request_order.order_id 唯一约束缺失");
        Integer rejectCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request'
                   AND column_name = 'reject_reason'
                """, Integer.class);
        assertEquals(1, rejectCol, "V9 biz_invoice_request.reject_reason 缺失");
        String amountType = jdbcTemplate.queryForObject("""
                SELECT CONCAT(data_type, '(', numeric_precision, ',', numeric_scale, ')')
                  FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_invoice_request_order'
                   AND column_name = 'invoiced_amount'
                """, String.class);
        assertEquals("decimal(12,2)", amountType);
    }

    @Test
    void v8DistExtensionColumnsAndIndexesExist() {
        Integer orderCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_order'
                   AND column_name = 'after_sale_expire_at' AND is_nullable = 'YES'
                """, Integer.class);
        assertEquals(1, orderCol, "V8 biz_order.after_sale_expire_at 缺失");
        Integer withdrawCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_commission_withdraw'
                   AND column_name = 'payout_voucher_no'
                """, Integer.class);
        assertEquals(1, withdrawCol, "V8 biz_commission_withdraw.payout_voucher_no 缺失");
        Integer indexes = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE()
                   AND ((table_name = 'biz_order' AND index_name = 'idx_order_after_sale_expire')
                     OR (table_name = 'biz_dist_commission_ledger'
                         AND index_name = 'idx_commission_ledger_unlock'))
                """, Integer.class);
        assertEquals(2, indexes, "V8 索引缺失");
    }

    @Test
    void v7ReturnExtensionColumnsAndIndexesExist() {
        Integer returnCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_return_order'
                   AND column_name IN ('gift_refund_mode', 'manual_refund_voucher_no')
                """, Integer.class);
        assertEquals(2, returnCols, "V7 biz_return_order 扩展列缺失");
        Integer itemCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_return_item'
                   AND column_name = 'refund_deduct_type'
                """, Integer.class);
        assertEquals(1, itemCol, "V7 biz_return_item.refund_deduct_type 缺失");
        Integer debtCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_return_gift_debt'
                   AND column_name = 'operator_id'
                """, Integer.class);
        assertEquals(1, debtCol, "V7 biz_return_gift_debt.operator_id 缺失");
        Integer indexCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_return_order'
                   AND index_name = 'idx_return_order_order_status'
                """, Integer.class);
        assertEquals(1, indexCount, "V7 idx_return_order_order_status 缺失");
    }

    @Test
    void v6CreditExtensionColumnsAndIndexesExist() {
        Integer billOrderCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_credit_bill_order'
                   AND column_name = 'is_paid_off' AND is_nullable = 'NO' AND column_default = '0'
                   AND data_type = 'tinyint'
                """, Integer.class);
        assertEquals(1, billOrderCol, "V6 biz_credit_bill_order.is_paid_off 缺失或定义不符");

        Integer repaymentCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_credit_repayment'
                   AND column_name IN ('payment_id', 'reject_reason', 'verify_by', 'verify_time')
                """, Integer.class);
        assertEquals(4, repaymentCols, "V6 biz_credit_repayment 扩展列缺失");

        Integer indexes = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE()
                   AND ((table_name = 'biz_credit_bill_order' AND index_name = 'idx_bill_order_bill_paid')
                     OR (table_name = 'biz_credit_repayment'
                         AND index_name IN ('idx_repayment_payment', 'idx_repayment_store_status',
                                            'uk_repayment_request_no')))
                """, Integer.class);
        assertEquals(4, indexes, "V6 索引缺失");

        Integer requestNoUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_credit_repayment'
                   AND index_name = 'uk_repayment_request_no' AND non_unique = 0
                """, Integer.class);
        assertEquals(1, requestNoUnique, "biz_credit_repayment.request_no 唯一索引缺失");
    }

    @Test
    void dbSessionTimezoneIsPlus8() {
        String tz = jdbcTemplate.queryForObject("SELECT @@session.time_zone", String.class);
        assertEquals("+08:00", tz, "Hikari connection-init-sql 应将会话时区固定为 +08:00");
    }

    @Test
    void v5ProductGiftFlagColumnExists() {
        Integer col = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_product_sku'
                   AND column_name = 'is_gift_only' AND is_nullable = 'NO' AND column_default = '0'
                """, Integer.class);
        assertEquals(1, col, "V5 biz_product_sku.is_gift_only 缺失或非 NOT NULL DEFAULT 0");
        String dataType = jdbcTemplate.queryForObject("""
                SELECT data_type FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_product_sku'
                   AND column_name = 'is_gift_only'
                """, String.class);
        assertEquals("tinyint", dataType);
    }

    @Test
    void v4PaymentExtensionColumnsAndIndexesExist() {
        Integer paymentCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_payment_record'
                   AND column_name IN ('biz_type', 'bank_remark')
                """, Integer.class);
        assertEquals(2, paymentCols, "V4 biz_payment_record 扩展列缺失");
        Integer refundCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_refund_record'
                   AND column_name IN ('retry_count', 'last_retry_time')
                """, Integer.class);
        assertEquals(2, refundCols, "V4 biz_refund_record 扩展列缺失");
        Integer paymentIndexes = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_payment_record'
                   AND index_name IN ('idx_payment_out_trade_no', 'idx_payment_status_update')
                """, Integer.class);
        assertEquals(2, paymentIndexes, "V4 biz_payment_record 索引缺失");
        Integer outRefundUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_refund_record'
                   AND index_name = 'uk_refund_out_refund_no' AND non_unique = 0
                """, Integer.class);
        assertEquals(1, outRefundUnique, "V4 biz_refund_record.out_refund_no 唯一索引缺失");
        Integer refundScanIndex = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_refund_record'
                   AND index_name = 'idx_refund_status_update'
                """, Integer.class);
        assertEquals(2, refundScanIndex, "V4 biz_refund_record 补偿扫描索引缺失");
    }

    @Test
    void v3OrderExtensionColumnsExist() {
        Integer orderCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_order'
                   AND column_name IN ('reassign_seq','pick_by','auto_receive_at','print_count','logistics_no',
                                       'driver_name','driver_plate','delivery_proof_url','share_token')
                """, Integer.class);
        assertEquals(9, orderCols, "V3 biz_order 扩展列缺失");
        Integer indexCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_order'
                   AND index_name IN ('idx_order_auto_receive','idx_order_share_token')
                """, Integer.class);
        assertEquals(2, indexCount, "V3 biz_order 索引缺失");
    }

    @Test
    void v2CustomerExtensionColumnsAndTableExist() {
        // V2：sys_user.sales_region_code / biz_store_member.permissions / 公海扫描索引 / 审计表
        Integer userCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'sys_user'
                   AND column_name = 'sales_region_code' AND is_nullable = 'YES'
                """, Integer.class);
        assertEquals(1, userCol, "sys_user.sales_region_code 缺失");

        Integer memberCol = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_store_member'
                   AND column_name = 'permissions' AND is_nullable = 'NO'
                """, Integer.class);
        assertEquals(1, memberCol, "biz_store_member.permissions 缺失");

        Integer indexCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_store'
                   AND index_name = 'idx_store_salesman_bind_time'
                """, Integer.class);
        assertEquals(1, indexCount, "biz_store.idx_store_salesman_bind_time 缺失");
    }

    @Test
    void allBusinessTablesCreated() {
        assertEquals(51, EXPECTED_BUSINESS_TABLES.size(), "契约表数量应为 51");

        List<String> actual = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' ORDER BY table_name",
                String.class);

        for (String table : EXPECTED_BUSINESS_TABLES) {
            assertTrue(actual.contains(table), "缺少表: " + table);
        }
        // 51 张业务表 + 1 张 flyway_schema_history = 52
        assertEquals(52, actual.size(), "实际表清单: " + actual);
    }

    @Test
    void commissionAccountTableMatchesContract() {
        // 汇总账户字段与金额精度
        List<String> cols = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_commission_account'
                """, String.class);
        assertTrue(cols.containsAll(List.of("id", "user_id", "available_balance", "frozen_withdraw_amount",
                "total_withdrawn", "version", "updated_at")), "biz_commission_account 列缺失: " + cols);

        String balanceType = jdbcTemplate.queryForObject("""
                SELECT CONCAT(data_type, '(', numeric_precision, ',', numeric_scale, ')')
                  FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_commission_account'
                   AND column_name = 'available_balance'
                """, String.class);
        assertEquals("decimal(12,2)", balanceType);

        // user_id 唯一
        Integer userUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'biz_commission_account'
                   AND non_unique = 0 AND column_name = 'user_id'
                """, Integer.class);
        assertTrue(userUnique != null && userUnique >= 1, "biz_commission_account.user_id 必须唯一");

        // 佣金流水支持 PAYOUT 负数支出：order_id/store_id/level/after_sale_expire_at 必须可空
        List<String> nullableCols = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_dist_commission_ledger'
                   AND column_name IN ('order_id', 'store_id', 'level', 'after_sale_expire_at')
                   AND is_nullable = 'YES'
                """, String.class);
        assertEquals(4, nullableCols.size(), "PAYOUT 流水所需可空列不完整: " + nullableCols);
    }

    @Test
    void statusChannelEnumsAlignedWithDocs() {
        // sys_user.status 注释包含 DELETED（账号注销），类型 VARCHAR 与 Java UserStatus 一致
        String userStatusComment = jdbcTemplate.queryForObject("""
                SELECT column_comment FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'sys_user' AND column_name = 'status'
                """, String.class);
        assertTrue(userStatusComment.contains("ENABLED") && userStatusComment.contains("DISABLED")
                && userStatusComment.contains("DELETED"), userStatusComment);

        // biz_payment_record.channel 仅真实资金渠道，不含 CREDIT
        String payChannelComment = jdbcTemplate.queryForObject("""
                SELECT column_comment FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_payment_record' AND column_name = 'channel'
                """, String.class);
        assertTrue(payChannelComment.contains("WECHAT_JSAPI") && payChannelComment.contains("OFFLINE_TRANSFER"), payChannelComment);
        assertTrue(!payChannelComment.contains("OFFLINE_TRANSFER/CREDIT"), "biz_payment_record.channel 不应包含 CREDIT: " + payChannelComment);

        // 自检关键字段存在：manual_frozen / overdue_locked / version
        List<String> creditAccountCols = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_credit_account'
                   AND column_name IN ('manual_frozen', 'overdue_locked', 'version', 'available_amount', 'frozen_amount')
                """, String.class);
        assertEquals(5, creditAccountCols.size(), "biz_credit_account 字段缺失: " + creditAccountCols);
        Integer versionCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name IN ('biz_order', 'biz_credit_bill')
                   AND column_name = 'version'
                """, Integer.class);
        assertEquals(2, versionCols, "biz_order 与 biz_credit_bill 均须有 version 乐观锁列");
        Integer ancestorCols = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'biz_dist_relation'
                   AND column_name IN ('parent_id', 'ancestor_path', 'depth')
                """, Integer.class);
        assertEquals(3, ancestorCols, "biz_dist_relation 须含 parent_id/ancestor_path/depth");
    }

    @Test
    void allTablesUseUtf8mb4AndInnoDb() {
        Integer mismatch = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema = DATABASE()
                   AND table_name <> 'flyway_schema_history'
                   AND (engine <> 'InnoDB' OR table_collation NOT LIKE 'utf8mb4%')
                """, Integer.class);
        assertEquals(0, mismatch, "所有业务表必须为 InnoDB + utf8mb4");
    }

    @Test
    void noFloatOrDoubleColumns() {
        Integer bad = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = DATABASE()
                   AND data_type IN ('float', 'double')
                """, Integer.class);
        assertEquals(0, bad, "严禁使用 float/double（金额必须 DECIMAL(12,2)）");
    }

    @Test
    void idempotentKeysAreUnique() {
        Integer tablesWithUniqueIdempotentKey = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT table_name) FROM information_schema.statistics
                 WHERE table_schema = DATABASE()
                   AND column_name = 'idempotent_key'
                   AND non_unique = 0
                   AND index_name <> 'PRIMARY'
                """, Integer.class);
        assertEquals(13, tablesWithUniqueIdempotentKey, "13 张含 idempotent_key 的表均须有唯一索引");
    }

    @Test
    void returnGiftDeductHasUniqueOrderGiftLine() {
        Integer uniqueComposite = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT index_name
                      FROM information_schema.statistics
                     WHERE table_schema = DATABASE()
                       AND table_name = 'biz_return_gift_deduct'
                       AND non_unique = 0
                       AND column_name IN ('order_id', 'gift_line_id')
                     GROUP BY index_name
                    HAVING COUNT(*) = 2
                ) t
                """, Integer.class);
        assertTrue(uniqueComposite != null && uniqueComposite >= 1, "biz_return_gift_deduct 必有 UNIQUE(order_id, gift_line_id)");
    }

    @Test
    void seedConfigAndRolesMatchContract() {
        assertEquals("2", jdbcTemplate.queryForObject(
                "SELECT config_value FROM sys_config WHERE config_key = 'MAX_COMMISSION_LEVEL'", String.class));
        assertEquals("15", jdbcTemplate.queryForObject(
                "SELECT config_value FROM sys_config WHERE config_key = 'auto_receive_days'", String.class));
        assertEquals("90", jdbcTemplate.queryForObject(
                "SELECT config_value FROM sys_config WHERE config_key = 'customer_public_sea_days'", String.class));
        assertEquals("15", jdbcTemplate.queryForObject(
                "SELECT config_value FROM sys_config WHERE config_key = 'repay_day_of_month'", String.class));
        assertEquals("SHIPPED_AT", jdbcTemplate.queryForObject(
                "SELECT config_value FROM sys_config WHERE config_key = 'bill_cutoff_basis'", String.class));
        assertEquals("PROPORTIONAL", jdbcTemplate.queryForObject(
                "SELECT config_value FROM sys_config WHERE config_key = 'commission_clawback_policy'", String.class));
        assertEquals(9, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_config", Integer.class));
        // 种子角色恰为 9 个内置角色编码（测试夹具额外插入的角色不参与此断言）
        List<String> seedRoleCodes = jdbcTemplate.queryForList(
                "SELECT code FROM sys_role WHERE id <= 9 ORDER BY id", String.class);
        assertEquals(List.of("SUPER_ADMIN", "ADMIN", "FINANCE", "WAREHOUSE", "SALES_MANAGER",
                "SALESMAN", "PROMOTER", "STORE_OWNER", "STORE_STAFF"), seedRoleCodes);
        // 不插入测试垃圾订单数据
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_order", Integer.class));
    }
}
