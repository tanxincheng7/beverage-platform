package com.beverage.platform.auth.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.springframework.data.redis.core.StringRedisTemplate;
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
    private static final int LOGIN_MAX_FAILURES = 5;
    private static final Duration LOGIN_LOCK_TTL = Duration.ofMinutes(15);
    private static final String LOGIN_FAIL_KEY_PREFIX = "auth:login:fail:";
    private static final String LOGIN_LOCK_KEY_PREFIX = "auth:login:lock:";
    private static final String DIST_NODE_STATUS_ACTIVE = "ACTIVE";
    private static final String DIST_NODE_STATUS_DISABLED = "DISABLED";

    private final SysUserMapper sysUserMapper;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;

    public AuthService(SysUserMapper sysUserMapper,
                       org.springframework.security.crypto.password.PasswordEncoder passwordEncoder,
                       JdbcTemplate jdbcTemplate,
                       StringRedisTemplate stringRedisTemplate) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public LoginVo login(LoginRequest request) {
        String phone = request == null || request.phone() == null ? "" : request.phone().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        String failKey = LOGIN_FAIL_KEY_PREFIX + phone;
        String lockKey = LOGIN_LOCK_KEY_PREFIX + phone;
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey))) {
            throw new BizException(CommonErrorCode.RATE_LIMITED, "登录失败次数过多，请 15 分钟后再试");
        }
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getPhone, phone));
        boolean credentialsMatch = user != null
                && user.getPasswordHash() != null
                && passwordEncoder.matches(password, user.getPasswordHash());
        if (!credentialsMatch) {
            // 防枚举：账号不存在与密码错误统一返回 AUTH_401_002；连续失败 5 次锁定 15 分钟
            Long failures = stringRedisTemplate.opsForValue().increment(failKey);
            long failCount = failures == null ? 1L : failures;
            if (failCount == 1L) {
                stringRedisTemplate.expire(failKey, LOGIN_LOCK_TTL);
            }
            if (failCount >= LOGIN_MAX_FAILURES) {
                stringRedisTemplate.opsForValue().set(lockKey, "1", LOGIN_LOCK_TTL);
                stringRedisTemplate.delete(failKey);
                throw new BizException(CommonErrorCode.RATE_LIMITED, "登录失败次数过多，请 15 分钟后再试");
            }
            throw new BizException(AuthErrorCode.BAD_CREDENTIALS);
        }
        if (!UserStatus.ENABLED.name().equals(user.getStatus())) {
            throw new BizException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        // 登录成功清零该手机号失败计数
        stringRedisTemplate.delete(failKey);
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
        assertNoActiveOwnedStores(userId);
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
        // 同步禁用分销关系节点，防止注销账号继续作为下线受益人计提佣金（只改状态，保留历史账本）
        jdbcTemplate.update("""
                UPDATE biz_dist_relation
                   SET status = ?, update_by = ?, update_time = NOW()
                 WHERE user_id = ? AND status = ?
                """, DIST_NODE_STATUS_DISABLED, userId, userId, DIST_NODE_STATUS_ACTIVE);
    }

    /** 防止注销后留下孤儿在营门店：仍为任一 ACTIVE 门店 owner_user_id 的账号直接拦截 */
    private void assertNoActiveOwnedStores(Long userId) {
        Integer activeOwned = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_store
                 WHERE owner_user_id = ? AND deleted = 0 AND status = ?
                """, Integer.class, userId, StoreStatus.ACTIVE.name());
        if (activeOwned != null && activeOwned > 0) {
            throw new BizException(CommonErrorCode.CONFLICT,
                    "您仍是在营门店的主账号（OWNER），请先完成门店主账号移交或联系管理员停用门店后再注销");
        }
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
