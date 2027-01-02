package com.beverage.platform.auth.controller;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.auth.dto.DeleteAccountRequest;
import com.beverage.platform.auth.dto.LoginRequest;
import com.beverage.platform.auth.dto.LoginVo;
import com.beverage.platform.auth.dto.MeVo;
import com.beverage.platform.auth.dto.SmokeVo;
import com.beverage.platform.auth.dto.SwitchStoreRequest;
import com.beverage.platform.auth.dto.WechatLoginRequest;
import com.beverage.platform.auth.facade.StoreAuthFacade;
import com.beverage.platform.auth.service.AuthService;
import com.beverage.platform.auth.service.WechatAuthService;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.context.StoreContext;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Auth 认证")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final StoreAuthFacade storeAuthFacade;
    private final WechatAuthService wechatAuthService;

    public AuthController(AuthService authService, StoreAuthFacade storeAuthFacade,
                          WechatAuthService wechatAuthService) {
        this.authService = authService;
        this.storeAuthFacade = storeAuthFacade;
        this.wechatAuthService = wechatAuthService;
    }

    @Operation(summary = "手机号+密码登录（Sa-Token 会话写 Redis）")
    @PostMapping("/login")
    public ApiResult<LoginVo> login(@Valid @RequestBody LoginRequest request) {
        return ApiResult.ok(authService.login(request));
    }

    @Operation(summary = "微信一键登录（占位 fail-closed；wechat.auth.enabled 默认 false）")
    @PostMapping("/login/wechat")
    public ApiResult<LoginVo> loginByWechat(@Valid @RequestBody WechatLoginRequest request) {
        return ApiResult.ok(wechatAuthService.login(request));
    }

    @Operation(summary = "登出（销毁 Redis 会话）")
    @PostMapping("/logout")
    public ApiResult<Void> logout() {
        authService.logout();
        return ApiResult.ok();
    }

    @Operation(summary = "账号自助注销（需 confirmText=DELETE；单事务匿名化并踢出登录态）")
    @PostMapping("/delete-account")
    public ApiResult<Void> deleteAccount(@Valid @RequestBody DeleteAccountRequest request) {
        long userId = StpUtil.getLoginIdAsLong();
        authService.deleteAccount(userId, request.confirmText());
        // 数据库事务已提交后再注销 Sa-Token 登录态，避免事务回滚时误踢会话
        StpUtil.logout(userId);
        return ApiResult.ok();
    }

    @Operation(summary = "当前登录用户基础信息与角色列表（供管理后台按角色过滤菜单/路由）")
    @GetMapping("/me")
    public ApiResult<MeVo> me() {
        long loginId = StpUtil.getLoginIdAsLong();
        String nickname = StpUtil.getSession().getString("nickname");
        return ApiResult.ok(new MeVo(loginId, nickname, StpUtil.getRoleList()));
    }

    @Operation(summary = "Boot 4.1.3 + Sa-Token + Redis + Jackson 3 冒烟接口（需权限 auth:smoke）")
    @SaCheckPermission("auth:smoke")
    @GetMapping("/smoke")
    public ApiResult<SmokeVo> smoke() {
        long loginId = StpUtil.getLoginIdAsLong();
        SaSession session = StpUtil.getSession();
        SmokeVo vo = new SmokeVo(
                String.valueOf(loginId),
                session.getString("nickname"),
                LocalDateTime.now(),
                new BigDecimal("1234.50"),
                StpUtil.getTokenValue());
        return ApiResult.ok(vo);
    }

    @Operation(summary = "切换当前门店（校验启用成员关系，否则 AUTH_403_003）")
    @PostMapping("/switch-store")
    public ApiResult<StoreContext> switchStore(@Valid @RequestBody SwitchStoreRequest request) {
        return ApiResult.ok(storeAuthFacade.switchCurrentStore(request.storeId()));
    }

    @Operation(summary = "获取当前门店上下文（含 OWNER 权限位）")
    @GetMapping("/store-context")
    public ApiResult<StoreContext> storeContext() {
        return ApiResult.ok(storeAuthFacade.currentStoreContext());
    }
}
