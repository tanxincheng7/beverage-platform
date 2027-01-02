/**
 * 运行环境配置：默认指向本地开发后端；生产/测试地址必须通过构建环境变量注入，严禁硬编码生产域名或密钥。
 * 说明：H5 端默认走同源 /api（由 Vite devServer/网关代理到本地 8080），避免浏览器跨域；
 * App 与微信小程序默认直连本地 http://127.0.0.1:8080（真机调试时通过 VITE_API_BASE_URL 覆盖为可达地址）。
 */
export const LOCAL_API_BASE_URL = 'http://127.0.0.1:8080'

function resolveApiBaseUrl(): string {
  const configured = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/+$/, '')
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

/** 隐私政策版本：协议正文更新时递增，用于重新征得同意 */
export const PRIVACY_VERSION = '1.0'

/** 平台客服/业务员联系电话：由构建环境变量注入占位号码，严禁在源码中硬编码真实手机号 */
export const SERVICE_PHONE: string = (import.meta.env.VITE_SERVICE_PHONE || '').trim()
