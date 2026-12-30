package com.beverage.platform.auth.facade;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.context.StoreContextHolder;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.exception.BizException;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;

/**
 * {@link StoreAuthFacade} 实现：基于 Sa-Token 登录态 + 实时查询 biz_store_member / biz_store 构建门店上下文。
 */
@Component
public class StoreAuthFacadeImpl implements StoreAuthFacade {

    private static final String SESSION_CURRENT_STORE_ID = "currentStoreId";

    private final JdbcTemplate jdbcTemplate;

    public StoreAuthFacadeImpl(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private record MembershipRow(Long storeId, String memberRole, String authStatus) {
    }

    @Override
    public StoreContext resolveCurrentStoreContextOrNull() {
        long userId = StpUtil.getLoginIdAsLong();
        SaSession session = StpUtil.getSession();
        Long desiredStoreId = parseStoreId(session.get(SESSION_CURRENT_STORE_ID));

        MembershipRow row = desiredStoreId == null ? null : findEnabledMembership(userId, desiredStoreId);
        if (row == null) {
            row = findDefaultEnabledMembership(userId);
            if (row != null && !row.storeId().equals(desiredStoreId)) {
                session.set(SESSION_CURRENT_STORE_ID, row.storeId());
            }
        }
        return row == null ? null : toContext(userId, row);
    }

    @Override
    public StoreContext currentStoreContext() {
        StoreContext context = resolveCurrentStoreContextOrNull();
        if (context == null) {
            throw new BizException(AuthErrorCode.NOT_STORE_MEMBER);
        }
        return context;
    }

    @Override
    public StoreContext switchCurrentStore(Long requestedStoreId) {
        long userId = StpUtil.getLoginIdAsLong();
        MembershipRow row = findEnabledMembership(userId, requestedStoreId);
        if (row == null) {
            throw new BizException(AuthErrorCode.NOT_STORE_MEMBER);
        }
        StpUtil.getSession().set(SESSION_CURRENT_STORE_ID, requestedStoreId);
        return toContext(userId, row);
    }

    @Override
    public StoreContext requireCurrentStoreMember() {
        StoreContext context = currentStoreContext();
        StoreContextHolder.set(context);
        return context;
    }

    @Override
    public StoreContext requireCurrentStoreOwner() {
        // 先完成 OWNER 校验再写 ThreadLocal，避免校验失败抛异常时残留上下文
        StoreContext context = currentStoreContext();
        if (!StoreMemberRole.OWNER.name().equals(context.memberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
        StoreContextHolder.set(context);
        return context;
    }

    private MembershipRow findEnabledMembership(long userId, Long storeId) {
        if (storeId == null) {
            return null;
        }
        List<MembershipRow> rows = jdbcTemplate.query("""
                SELECT m.member_role, s.auth_status
                  FROM biz_store_member m
                  JOIN biz_store s ON s.id = m.store_id AND s.deleted = 0
                 WHERE m.user_id = ? AND m.store_id = ? AND m.status = 'ENABLED'
                 LIMIT 1
                """, (rs, i) -> new MembershipRow(storeId, rs.getString("member_role"), rs.getString("auth_status")),
                userId, storeId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private MembershipRow findDefaultEnabledMembership(long userId) {
        List<MembershipRow> rows = jdbcTemplate.query("""
                SELECT m.store_id, m.member_role, s.auth_status
                  FROM biz_store_member m
                  JOIN biz_store s ON s.id = m.store_id AND s.deleted = 0
                 WHERE m.user_id = ? AND m.status = 'ENABLED'
                 ORDER BY m.is_default DESC, m.id ASC
                 LIMIT 1
                """, (rs, i) -> new MembershipRow(rs.getLong("store_id"), rs.getString("member_role"), rs.getString("auth_status")),
                userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private StoreContext toContext(long userId, MembershipRow row) {
        boolean owner = StoreMemberRole.OWNER.name().equals(row.memberRole());
        return new StoreContext(userId, row.storeId(), row.memberRole(), row.authStatus(), owner, owner);
    }

    private Long parseStoreId(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Long.valueOf(raw.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
