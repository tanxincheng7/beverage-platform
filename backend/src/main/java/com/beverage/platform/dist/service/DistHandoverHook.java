package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.HandoverBizType;
import com.beverage.platform.common.enums.HandoverMode;
import com.beverage.platform.common.spi.HandoverContext;
import com.beverage.platform.common.spi.HandoverDomainHook;
import com.beverage.platform.dist.entity.CommissionAccount;
import com.beverage.platform.dist.mapper.CommissionAccountMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 离职交接佣金域 Hook：
 * - 将离职业务员关系节点及其整棵子树迁移至接收业务员节点下，离职节点置 DISABLED、无孤儿节点；
 * - 若离职业务员佣金账户 available_balance < 0，严禁清零抹除，保留负余额账户并写入交接审计摘要。
 */
@Service
public class DistHandoverHook implements HandoverDomainHook {

    private final DistTreeService treeService;
    private final CommissionAccountMapper accountMapper;
    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public DistHandoverHook(DistTreeService treeService, CommissionAccountMapper accountMapper,
                            JdbcTemplate jdbcTemplate, JsonMapper jsonMapper) {
        this.treeService = treeService;
        this.accountMapper = accountMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String domain() {
        return HandoverBizType.COMMISSION.name();
    }

    @Override
    public void onStoreHandover(HandoverContext context) {
        if (context == null || context.fromUserId() == null || context.toUserId() == null) {
            return;
        }
        if (context.mode() != HandoverMode.RESIGNATION) {
            // 部分门店划转：严禁迁移或停用离职人员组织树，也不影响其在职佣金账户
            return;
        }
        CommissionAccount account = accountMapper.selectByUserIdForUpdate(context.fromUserId());
        BigDecimal negativeBalance = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (account != null && account.getAvailableBalance() != null
                && account.getAvailableBalance().compareTo(BigDecimal.ZERO) < 0) {
            negativeBalance = account.getAvailableBalance().setScale(2, RoundingMode.HALF_UP);
        }
        DistTreeService.HandoverMoveResult moved = treeService.moveSubtreeForHandover(context.fromUserId(),
                context.toUserId(), context.operatorId());
        boolean hasNegative = negativeBalance.compareTo(BigDecimal.ZERO) < 0;
        if (!moved.moved() && !hasNegative) {
            return;
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("fromUserId", context.fromUserId());
        summary.put("toUserId", context.toUserId());
        summary.put("relationNodeId", moved.fromRelationNodeId());
        summary.put("movedNodeIds", moved.movedNodeIds());
        summary.put("relationStatus", moved.fromNodeStatus());
        summary.put("negativeBalance", negativeBalance);
        summary.put("retainedNegativeBalance", hasNegative);
        summary.put("note", hasNegative ? "负数待追偿余额已保留并挂账" : "无负数待追偿余额");
        appendCommissionSummary(context.handoverLogId(), summary);
        insertCommissionHandoverLog(context, moved, summary, negativeBalance, hasNegative);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void appendCommissionSummary(Long handoverLogId, Map<String, Object> summary) {
        if (handoverLogId == null) {
            return;
        }
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT snapshot FROM biz_handover_log WHERE id = ?", String.class, handoverLogId);
        if (rows.isEmpty()) {
            return;
        }
        Map<String, Object> root = new LinkedHashMap<>();
        String snapshot = rows.get(0);
        if (snapshot != null && !snapshot.isBlank()) {
            try {
                Map parsed = jsonMapper.readValue(snapshot, Map.class);
                if (parsed != null) {
                    root.putAll(parsed);
                }
            } catch (RuntimeException ignored) {
                // 保持原快照为空对象并写入佣金摘要
            }
        }
        root.put("commission", summary);
        jdbcTemplate.update("UPDATE biz_handover_log SET snapshot = ? WHERE id = ?",
                jsonMapper.writeValueAsString(root), handoverLogId);
    }

    private void insertCommissionHandoverLog(HandoverContext context, DistTreeService.HandoverMoveResult moved,
                                             Map<String, Object> summary, BigDecimal negativeBalance,
                                             boolean hasNegative) {
        String remark = hasNegative
                ? "佣金域交接摘要：负数待追偿余额 " + negativeBalance.toPlainString() + " 已保留挂账"
                : "佣金域交接摘要";
        jdbcTemplate.update("""
                INSERT INTO biz_handover_log
                    (id, biz_type, from_user_id, to_user_id, operator_id, transfer_count, biz_ids, snapshot, remark)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, IdWorker.getId(), HandoverBizType.COMMISSION.name(), context.fromUserId(),
                context.toUserId(), context.operatorId(), moved.movedNodeIds() == null ? 0 : moved.movedNodeIds().size(),
                jsonMapper.writeValueAsString(moved.movedNodeIds() == null ? List.of() : moved.movedNodeIds()),
                jsonMapper.writeValueAsString(summary), remark);
    }
}
