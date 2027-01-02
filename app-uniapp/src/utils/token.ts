import { PRIVACY_VERSION } from '@/config'

const TOKEN_KEY = 'beverage_app_token'
const TOKEN_NAME_KEY = 'beverage_app_token_name'
const PRIVACY_KEY = 'beverage_app_privacy_version'
const MASKED_PHONE_KEY = 'beverage_app_masked_phone'

type SessionResetHandler = () => void
const sessionResetHandlers: SessionResetHandler[] = []

/** 注册会话清理监听（auth store 用其同步重置 Pinia 内存态，避免请求层与 store 相互 import 形成循环依赖） */
export function registerSessionResetHandler(handler: SessionResetHandler): void {
  sessionResetHandlers.push(handler)
}

function readStorage(key: string): string {
  try {
    const value = uni.getStorageSync(key)
    return typeof value === 'string' ? value : ''
  } catch {
    return ''
  }
}

function writeStorage(key: string, value: string): void {
  try {
    uni.setStorageSync(key, value)
  } catch {
    // 本地存储不可用时仅影响记住登录态，不抛出业务异常
  }
}

export function getToken(): string {
  return readStorage(TOKEN_KEY)
}

export function getTokenName(): string {
  return readStorage(TOKEN_NAME_KEY) || 'satoken'
}

export function saveToken(tokenName: string, tokenValue: string): void {
  writeStorage(TOKEN_KEY, tokenValue)
  writeStorage(TOKEN_NAME_KEY, tokenName || 'satoken')
}

export function clearToken(): void {
  try {
    uni.removeStorageSync(TOKEN_KEY)
    uni.removeStorageSync(TOKEN_NAME_KEY)
    uni.removeStorageSync(MASKED_PHONE_KEY)
  } catch {
    // ignore
  }
}

/** 仅持久化脱敏后的手机号用于“我的”页展示，绝不持久化明文手机号 */
export function getStoredMaskedPhone(): string {
  return readStorage(MASKED_PHONE_KEY)
}

export function saveStoredMaskedPhone(maskedPhone: string): void {
  writeStorage(MASKED_PHONE_KEY, maskedPhone)
}

/** 清除登录态并通知已注册的会话清理监听（401 统一出口） */
export function clearSessionAndNotify(): void {
  clearToken()
  sessionResetHandlers.forEach((handler) => {
    try {
      handler()
    } catch {
      // 单个监听异常不影响其余清理
    }
  })
}

/** 是否已同意当前版本《用户隐私政策》；未同意前禁止任何业务请求与第三方 SDK 初始化 */
export function isPrivacyAccepted(): boolean {
  return readStorage(PRIVACY_KEY) === PRIVACY_VERSION
}

export function acceptPrivacy(): void {
  writeStorage(PRIVACY_KEY, PRIVACY_VERSION)
}
