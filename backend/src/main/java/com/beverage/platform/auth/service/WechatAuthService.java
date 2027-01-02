package com.beverage.platform.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.beverage.platform.auth.dto.LoginVo;
import com.beverage.platform.auth.dto.WechatLoginRequest;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;

/**
 * 微信一键登录占位实现：严格 fail-closed。
 * - wechat.auth.enabled 默认 false → 400 COMMON_400_003「微信一键登录暂未开通，请使用手机号登录」；
 * - 即使配置为 true，在未接入企业 AppID/Secret 与 code2session 真实交换前仍拒绝，绝不伪造 openid/unionid 或签发令牌；
 * - 不硬编码任何真实 Secret，不打印 code/bindPhone。
 */
@Service
public class WechatAuthService {

    private static final Logger log = LoggerFactory.getLogger(WechatAuthService.class);

    private final boolean enabled;

    public WechatAuthService(@Value("${wechat.auth.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public LoginVo login(WechatLoginRequest request) {
        if (!enabled) {
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "微信一键登录暂未开通，请使用手机号登录");
        }
        // 开关打开但尚未接入真实 code2session 交换与账号绑定逻辑：保持 fail-closed，禁止假登录
        log.warn("wechat auth enabled but real code2session integration is not configured; reject login fail-closed");
        throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "微信登录渠道尚未完成配置，请使用手机号登录");
    }
}
