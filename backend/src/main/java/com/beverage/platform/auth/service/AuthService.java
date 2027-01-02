package com.beverage.platform.auth.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.auth.dto.LoginRequest;
import com.beverage.platform.auth.dto.LoginVo;
import com.beverage.platform.auth.entity.SysUser;

import com.beverage.platform.auth.mapper.SysUserMapper;
import com.beverage.platform.common.enums.CreditBillStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.ReturnStatus;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.enums.StoreMemberStatus;
import com.beverage.platform.common.enums.StoreStatus;
import com.beverage.platform.common.enums.UserStatus;
import com.beverage.platform.common.enums.WithdrawStatus;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;

/**
 * 认证服务：登录 / 登出，登录态由 Sa-Token 持久化到 Redis。
 */
@Service
public class AuthService {

    private static final String CONFIRM_DELETE_TEXT = "DELETE";

    private final SysUserMapper sysUserMapper;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    public AuthService(SysUserMapper sysUserMapper,
                       org.springframework.security.crypto.password.PasswordEncoder passwordEncoder,
                       JdbcTemplate jdbcTemplate) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    public LoginVo login(LoginRequest request) {
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getPhone, request.phone()));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BizException(AuthErrorCode.BAD_CREDENTIALS);
        }
        if (!UserStatus.ENABLED.name().equals(user.getStatus())) {
            throw new BizException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        StpUtil.login(user.getId());
        SaSession session = StpUtil.getSession();
        session.set("nickname", user.getNickname());
        session.set("phone", user.getPhone());
        session.set("loginTime", LocalDateTime.now().toString());

        sysUserMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getLastLoginTime, LocalDateTime.now()));

        return new LoginVo(StpUtil.getTokenName(), StpUtil.getTokenValue(), user.getId(), user.getNickname());
    }

    public void logout() {
        StpUtil.logout();
    }

    /**
     * 账号自助注销（单事务）：仅操作当前登录用户自身。
     * 前置阻断：OWNER 名下启用门店存在未结清赊销账单 / 未完结订单 / 在途售后，或佣金余额为负 / 存在待审核提现。
     * 注销动作：status=DELETED、deleted_at=NOW()、phone 匿名化为 DEL+base36(id)（≤20 字符释放唯一键）、
     * 清空第三方身份标识与密码哈希、禁用门店成员关系；历史订单/账本不删除。
     */
    @Transactional
    public void deleteAccount(Long userId, String confirmText) {
        if (userId == null) {
            throw new BizException(AuthErrorCode.NOT_LOGIN);
        }
        if (confirmText == null || !CONFIRM_DELETE_TEXT.equals(confirmText.trim())) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "请提交 confirmText=DELETE 以确认注销账号");
        }
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BizException(AuthErrorCode.NOT_LOGIN);
        }
        if (UserStatus.DELETED.name().equals(user.getStatus())) {
            throw new BizException(CommonErrorCode.CONFLICT, "账号已注销");
        }
        assertNoOwnerStoreBlockers(userId);
        assertNoCommissionBlockers(userId);

        String anonymizedPhone = anonymizePhone(userId);
        int affected = jdbcTemplate.update("""
                UPDATE sys_user
                   SET status = ?, deleted_at = NOW(), phone = ?, password_hash = '',
                       wechat_unionid = NULL, wechat_openid_mp = NULL, wechat_openid_app = NULL,
                       update_by = ?, update_time = NOW()
                 WHERE id = ? AND deleted = 0 AND status <> ?
                """, UserStatus.DELETED.name(), anonymizedPhone, userId, userId, UserStatus.DELETED.name());
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT, "账号状态已变更，请刷新后重试");
        }
        jdbcTemplate.update("""
                UPDATE biz_store_member
                   SET status = ?, update_by = ?, update_time = NOW()
                 WHERE user_id = ? AND status = ?
                """, StoreMemberStatus.DISABLED.name(), userId, userId, StoreMemberStatus.ENABLED.name());
    }

    private void assertNoOwnerStoreBlockers(Long userId) {
        List<Long> ownedStoreIds = jdbcTemplate.queryForList("""
                SELECT b.id
                  FROM biz_store_member m
                  JOIN biz_store b ON b.id = m.store_id AND b.deleted = 0 AND b.status = ?
                 WHERE m.user_id = ? AND m.member_role = ? AND m.status = ?
                 ORDER BY b.id
                """, Long.class, StoreStatus.ACTIVE.name(), userId, StoreMemberRole.OWNER.name(),
                StoreMemberStatus.ENABLED.name());
        if (ownedStoreIds.isEmpty()) {
            return;
        }
        String storeIn = placeholders(ownedStoreIds.size());

        List<Object> billArgs = new ArrayList<>(ownedStoreIds);
        billArgs.add(CreditBillStatus.WAIT_REPAYMENT.name());
        billArgs.add(CreditBillStatus.PART_PAID.name());
        Integer unpaidBills = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_credit_bill WHERE deleted = 0 AND store_id IN (" + storeIn
                        + ") AND status IN (?, ?)", Integer.class, billArgs.toArray());
        if (unpaidBills != null && unpaidBills > 0) {
            throw new BizException(CommonErrorCode.CONFLICT, "名下门店存在未结清赊销账单，请先结清后再注销账号");
        }

        List<OrderStatus> unfinishedStatuses = List.of(
                OrderStatus.WAIT_PAY, OrderStatus.WAIT_OWNER_CONFIRM, OrderStatus.PAID_WAIT_PICK,
                OrderStatus.PICKING, OrderStatus.SHIPPED, OrderStatus.REFUNDING);
        List<Object> orderArgs = new ArrayList<>(ownedStoreIds);
        unfinishedStatuses.forEach(status -> orderArgs.add(status.name()));
        Integer unfinishedOrders = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_order WHERE deleted = 0 AND store_id IN (" + storeIn
                        + ") AND status IN (" + placeholders(unfinishedStatuses.size()) + ")",
                Integer.class, orderArgs.toArray());
        if (unfinishedOrders != null && unfinishedOrders > 0) {
            throw new BizException(CommonErrorCode.CONFLICT, "名下门店存在未完结订单，请先完结或取消后再注销账号");
        }

        List<ReturnStatus> inflightReturns = List.of(
                ReturnStatus.PENDING, ReturnStatus.APPROVED, ReturnStatus.GOODS_RECEIVED);
        List<Object> returnArgs = new ArrayList<>(ownedStoreIds);
        inflightReturns.forEach(status -> returnArgs.add(status.name()));
        Integer openReturns = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_return_order WHERE deleted = 0 AND store_id IN (" + storeIn
                        + ") AND status IN (" + placeholders(inflightReturns.size()) + ")",
                Integer.class, returnArgs.toArray());
        if (openReturns != null && openReturns > 0) {
            throw new BizException(CommonErrorCode.CONFLICT, "名下门店存在在途售后单，请先处理完成后再注销账号");
        }
    }

    private void assertNoCommissionBlockers(Long userId) {
        List<BigDecimal> balances = jdbcTemplate.queryForList(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", BigDecimal.class, userId);
        if (!balances.isEmpty() && balances.get(0) != null
                && balances.get(0).compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(CommonErrorCode.CONFLICT, "佣金账户存在负数待追偿余额，暂不可注销账号");
        }
        Integer pendingWithdraws = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_commission_withdraw WHERE user_id = ? AND status = ?",
                Integer.class, userId, WithdrawStatus.PENDING_REVIEW.name());
        if (pendingWithdraws != null && pendingWithdraws > 0) {
            throw new BizException(CommonErrorCode.CONFLICT, "存在待审核提现申请，请先处理后再注销账号");
        }
    }

    private static String anonymizePhone(Long userId) {
        String encoded = Long.toString(userId, 36).toUpperCase(Locale.ROOT);
        String anonymized = "DEL" + encoded;
        if (anonymized.length() > 20) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "账号匿名化标识超长");
        }
        return anonymized;
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }
}
