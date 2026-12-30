package com.beverage.platform.auth.service;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.auth.dto.LoginRequest;
import com.beverage.platform.auth.dto.LoginVo;
import com.beverage.platform.auth.entity.SysUser;

import com.beverage.platform.auth.mapper.SysUserMapper;
import com.beverage.platform.common.enums.UserStatus;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;

/**
 * 认证服务：登录 / 登出，登录态由 Sa-Token 持久化到 Redis。
 */
@Service
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    public AuthService(SysUserMapper sysUserMapper,
                       org.springframework.security.crypto.password.PasswordEncoder passwordEncoder) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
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
}
