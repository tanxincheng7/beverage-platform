/**
 * 运行环境配置：默认指向本地开发后端；生产/测试地址必须通过构建环境变量注入，严禁硬编码生产域名或密钥。
 * 说明：H5 端默认走同源 /api（由 Vite devServer/网关代理到本地 8080），避免浏览器跨域；
 * App 与微信小程序默认直连本地 http://127.0.0.1:8080（真机调试时通过 VITE_API_BASE_URL 覆盖为可达地址）。
 */
export const LOCAL_API_BASE_URL = 'http://127.0.0.1:8080'

function resolveApiBaseUrl(): string {
  const configured = (import.meta.env.VITE_API_BASE_URL || '').trim().replace(/\/+$/, '')
  const isDev = Boolean(import.meta.env.DEV)
  // 非 H5 端（微信小程序 / App）生产构建必须显式提供可达的 HTTPS 后端地址，禁止静默回退 127.0.0.1
  let enforceProductionHttps = false
  // #ifdef MP-WEIXIN
  enforceProductionHttps = true
  // #endif
  // #ifdef APP-PLUS
  enforceProductionHttps = true
  // #endif
  if (enforceProductionHttps && !isDev) {
    if (!configured) {
      throw new Error(
        '生产构建缺少 VITE_API_BASE_URL：请在构建环境注入 https:// 可达后端域名（严禁使用 localhost/127.0.0.1 占位）'
      )
    }
    const lower = configured.toLowerCase()
    const isHttps = lower.startsWith('https://')
    const isLoopback = /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?(\/|$)/.test(lower)
    if (!isHttps || isLoopback) {
      throw new Error(
        '生产构建 VITE_API_BASE_URL 必须为 https:// 且不得指向 localhost/127.0.0.1；请检查构建环境变量'
      )
    }
    return configured
  }
  if (configured) {
    return configured
  }
  let resolved = LOCAL_API_BASE_URL
  // #ifdef H5
  resolved = ''
  // #endif
  return resolved
}

export const API_BASE_URL: string = resolveApiBaseUrl()

/** 小程序/App 微信一键登录开关：默认关闭（后端 wechat.auth.enabled 未开时彻底不渲染按钮，避免必错 toast） */
export const WECHAT_LOGIN_ENABLED: boolean = (import.meta.env.VITE_WECHAT_LOGIN_ENABLED || '')
  .trim()
  .toLowerCase() === 'true'

/** 隐私政策版本：协议正文更新时递增，用于重新征得同意 */
export const PRIVACY_VERSION = '1.0'

/** 平台客服/业务员联系电话：由构建环境变量注入占位号码，严禁在源码中硬编码真实手机号 */
export const SERVICE_PHONE: string = (import.meta.env.VITE_SERVICE_PHONE || '').trim()
