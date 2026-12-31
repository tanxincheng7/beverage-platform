package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CreditAccountStatus;
import com.beverage.platform.common.enums.NotifyStatus;
import com.beverage.platform.common.util.MaskUtils;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.facade.CreditMaintenanceFacade;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditBillMapper;
import com.beverage.platform.credit.support.CreditAmounts;
import com.beverage.platform.credit.support.CreditConfigReader;

/**
 * 赊销每日维护：逾期扫描锁定 + 到期催收提醒（T-3 / T-0 / OVERDUE）。
 * 逾期判定一律使用数据库 CURDATE()；通知写 biz_notify_log（幂等键唯一、手机号脱敏、无明文手机号）。
 */
@Service
public class CreditMaintenanceService implements CreditMaintenanceFacade {

    private static final String BIZ_TYPE = "CREDIT";
    private static final String CHANNEL_IN_APP = "IN_APP";

    private final CreditAccountMapper creditAccountMapper;
    private final CreditBillMapper creditBillMapper;
    private final CreditConfigReader configReader;
    private final JdbcTemplate jdbcTemplate;

    public CreditMaintenanceService(CreditAccountMapper creditAccountMapper, CreditBillMapper creditBillMapper,
                                    CreditConfigReader configReader, JdbcTemplate jdbcTemplate) {
        this.creditAccountMapper = creditAccountMapper;
        this.creditBillMapper = creditBillMapper;
        this.configReader = configReader;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public int scanOverdueAccounts() {
        int graceDays = configReader.graceDays();
        creditBillMapper.markOverdueFlags(graceDays);
        String dbDate = configReader.currentDbDate();
        List<Long> accountIds = creditAccountMapper.selectOverdueAccountIdsToLock(graceDays);
        int locked = 0;
        for (Long accountId : accountIds) {
            if (creditAccountMapper.markOverdueLocked(accountId) != 1) {
                continue;
            }
            CreditAccount account = creditAccountMapper.selectById(accountId);
            if (account == null) {
                continue;
            }
            locked++;
            StoreContact contact = findStoreContact(account.getStoreId());
            if (contact == null) {
                continue;
            }
            String content = "授信账户" + account.getAccountNo() + "因逾期未结账单已锁定为"
                    + CreditAccountStatus.OVERDUE_LOCKED.name() + "，请及时还款";
            String baseKey = "credit:overdue:" + accountId + ":" + dbDate;
            if (contact.ownerUserId() != null) {
                insertNotify(accountId, "CREDIT_OVERDUE_LOCKED", "STORE_OWNER", contact.ownerUserId(),
                        maskPhone(contact.ownerPhone() == null ? contact.contactPhone() : contact.ownerPhone()),
                        content, baseKey);
            }
            if (contact.salesmanId() != null) {
                insertNotify(accountId, "CREDIT_OVERDUE_LOCKED", "SALESMAN", contact.salesmanId(),
                        maskPhone(contact.salesmanPhone()), content, baseKey + ":SALESMAN");
            }
        }
        return locked;
    }

    @Override
    public int sendRepaymentReminders() {
        int graceDays = configReader.graceDays();
        String dbDate = configReader.currentDbDate();
        List<ReminderRow> rows = jdbcTemplate.query("""
                SELECT id, bill_no, store_id, bill_month, due_date, unpaid_amount,
                       CASE
                           WHEN DATE_ADD(due_date, INTERVAL ? DAY) < CURDATE() THEN 'OVERDUE'
                           WHEN DATEDIFF(due_date, CURDATE()) = 3 THEN 'T-3'
                           WHEN DATEDIFF(due_date, CURDATE()) = 0 THEN 'T-0'
                           ELSE NULL
                       END AS stage
                  FROM biz_credit_bill
                 WHERE deleted = 0 AND status <> 'SETTLED' AND unpaid_amount > 0
                   AND (DATE_ADD(due_date, INTERVAL ? DAY) < CURDATE()
                        OR DATEDIFF(due_date, CURDATE()) = 3
                        OR DATEDIFF(due_date, CURDATE()) = 0)
                 ORDER BY id ASC
                """, (rs, i) -> new ReminderRow(rs.getLong("id"), rs.getString("bill_no"), rs.getLong("store_id"),
                rs.getString("bill_month"), rs.getDate("due_date").toLocalDate(),
                CreditAmounts.scale(rs.getBigDecimal("unpaid_amount")), rs.getString("stage")), graceDays, graceDays);
        int inserted = 0;
        for (ReminderRow row : rows) {
            if (row.stage() == null) {
                continue;
            }
            StoreContact contact = findStoreContact(row.storeId());
            if (contact == null) {
                continue;
            }
            String templateCode = switch (row.stage()) {
                case "T-3" -> "CREDIT_REMIND_T3";
                case "T-0" -> "CREDIT_REMIND_T0";
                default -> "CREDIT_REMIND_OVERDUE";
            };
            String content = "账单" + row.billNo() + "（账期" + row.billMonth() + "）应还金额"
                    + row.unpaidAmount().toPlainString() + "元，到期日" + row.dueDate() + "，请及时还款";
            String baseKey = "credit:remind:" + row.id() + ":" + row.stage() + ":" + dbDate;
            if (contact.ownerUserId() != null) {
                inserted += insertNotify(row.id(), templateCode, "STORE_OWNER", contact.ownerUserId(),
                        maskPhone(contact.ownerPhone() == null ? contact.contactPhone() : contact.ownerPhone()),
                        content, baseKey);
            }
            if (contact.salesmanId() != null) {
                inserted += insertNotify(row.id(), templateCode, "SALESMAN", contact.salesmanId(),
                        maskPhone(contact.salesmanPhone()), content, baseKey + ":SALESMAN");
            }
        }
        return inserted;
    }

    private int insertNotify(Long bizId, String templateCode, String receiverType, Long receiverId,
                             String phoneMask, String content, String idempotentKey) {
        try {
            return jdbcTemplate.update("""
                    INSERT INTO biz_notify_log
                        (id, biz_type, biz_id, template_code, channel, receiver_type, receiver_id,
                         receiver_phone_mask, content, idempotent_key, status, retry_count)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
                    """, IdWorker.getId(), BIZ_TYPE, bizId, templateCode, CHANNEL_IN_APP, receiverType, receiverId,
                    phoneMask, content, idempotentKey, NotifyStatus.PENDING.name());
        } catch (DuplicateKeyException e) {
            return 0;
        }
    }

    private StoreContact findStoreContact(Long storeId) {
        List<StoreContact> rows = jdbcTemplate.query("""
                SELECT s.owner_user_id, s.salesman_id, s.contact_phone,
                       ou.phone AS owner_phone, su.phone AS salesman_phone
                  FROM biz_store s
                  LEFT JOIN sys_user ou ON ou.id = s.owner_user_id
                  LEFT JOIN sys_user su ON su.id = s.salesman_id
                 WHERE s.id = ? AND s.deleted = 0
                """, (rs, i) -> new StoreContact(
                rs.getObject("owner_user_id") == null ? null : rs.getLong("owner_user_id"),
                rs.getObject("salesman_id") == null ? null : rs.getLong("salesman_id"),
                rs.getString("contact_phone"), rs.getString("owner_phone"), rs.getString("salesman_phone")), storeId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String maskPhone(String phone) {
        return phone == null || phone.isBlank() ? null : MaskUtils.maskPhone(phone);
    }

    private record ReminderRow(long id, String billNo, long storeId, String billMonth, LocalDate dueDate,
                               BigDecimal unpaidAmount, String stage) {
    }

    private record StoreContact(Long ownerUserId, Long salesmanId, String contactPhone, String ownerPhone,
                                String salesmanPhone) {
    }
}
