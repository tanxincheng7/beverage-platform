import { PAY_CHANNEL } from '@/constants/enums'
import type { PayChannel } from '@/types/order'
import { isPrivacyAccepted } from '@/utils/token'

/**
 * 端能力隔离：通过条件编译区分 APP-PLUS / MP-WEIXIN / H5。
 * 不集成任何商业地图 SDK；定位仅使用原生 gcj02；所有定位/相机/登录/支付能力在调用前校验隐私同意。
 */

export function isMpWeixin(): boolean {
  let result = false
  // #ifdef MP-WEIXIN
  result = true
  // #endif
  return result
}

export function isAppPlus(): boolean {
  let result = false
  // #ifdef APP-PLUS
  result = true
  // #endif
  return result
}

export function isH5(): boolean {
  let result = false
  // #ifdef H5
  result = true
  // #endif
  return result
}

function assertPrivacy(): void {
  if (!isPrivacyAccepted()) {
    throw new Error('请先阅读并同意用户隐私政策')
  }
}

/** 自定义导航栏状态栏高度（px） */
export function getStatusBarHeight(): number {
  try {
    const info = uni.getSystemInfoSync()
    return info.statusBarHeight ?? 0
  } catch {
    return 0
  }
}

/** 当前端默认现结支付渠道：小程序 JSAPI / App 微信支付 / H5 默认对公转账 */
export function defaultPayChannel(): PayChannel {
  let channel: PayChannel = PAY_CHANNEL.OFFLINE_TRANSFER
  // #ifdef MP-WEIXIN
  channel = PAY_CHANNEL.WECHAT_JSAPI
  // #endif
  // #ifdef APP-PLUS
  channel = PAY_CHANNEL.WECHAT_APP
  // #endif
  return channel
}

export interface PayChannelOption {
  value: PayChannel
  label: string
}

/**
 * 当前端可用的现结支付渠道（对齐 docs/compliance/04）：
 * - 微信小程序：仅微信小程序支付 + 对公转账（不提供支付宝支付）
 * - App：微信 App 支付 + 支付宝 App 支付 + 对公转账
 * - H5 自查：仅对公转账
 */
export function availablePayChannels(): PayChannelOption[] {
  if (isMpWeixin()) {
    return [
      { value: PAY_CHANNEL.WECHAT_JSAPI, label: '微信小程序支付' },
      { value: PAY_CHANNEL.OFFLINE_TRANSFER, label: '对公转账' }
    ]
  }
  if (isAppPlus()) {
    return [
      { value: PAY_CHANNEL.WECHAT_APP, label: '微信 App 支付' },
      { value: PAY_CHANNEL.ALIPAY_APP, label: '支付宝 App 支付' },
      { value: PAY_CHANNEL.OFFLINE_TRANSFER, label: '对公转账' }
    ]
  }
  return [{ value: PAY_CHANNEL.OFFLINE_TRANSFER, label: '对公转账' }]
}

/** 当前端可用的线上还款渠道（仅支付渠道，不含对公转账；线下还款走回单上传） */
export function availableOnlineRepayChannels(): PayChannelOption[] {
  return availablePayChannels().filter((option) => option.value !== PAY_CHANNEL.OFFLINE_TRANSFER)
}

export interface Gcj02Location {
  lng: string
  lat: string
}

function formatCoord(value: number): string {
  return value.toFixed(6)
}

/**
 * 原生定位（gcj02）：仅 App / 微信小程序调用系统或平台原生定位能力，一次性获取。
 * H5 浏览器定位坐标系为 WGS84 且依赖浏览器环境，为避免坐标体系不一致，H5 仅允许手动填写 gcj02 坐标。
 */
export function requestGcj02Location(): Promise<Gcj02Location> {
  return new Promise<Gcj02Location>((resolve, reject) => {
    try {
      assertPrivacy()
    } catch (err) {
      reject(err)
      return
    }
    let handled = false
    // #ifdef H5
    handled = true
    reject(new Error('H5 预览不支持原生 gcj02 定位，请手动填写 gcj02 坐标'))
    // #endif
    // #ifndef H5
    if (!handled) {
      handled = true
      uni.getLocation({
        type: 'gcj02',
        success: (res) => {
          if (typeof res.longitude !== 'number' || typeof res.latitude !== 'number') {
            reject(new Error('定位结果无效'))
            return
          }
          resolve({ lng: formatCoord(res.longitude), lat: formatCoord(res.latitude) })
        },
        fail: (err) => {
          reject(new Error(err?.errMsg || '定位失败，请检查位置权限'))
        }
      })
    }
    // #endif
  })
}

export interface PickedImage {
  tempFilePath: string
  size: number
}

/** 选择本地图片（相机/相册，按需调用），调用前必须已同意隐私政策 */
export function pickLocalImage(): Promise<PickedImage> {
  return new Promise<PickedImage>((resolve, reject) => {
    try {
      assertPrivacy()
    } catch (err) {
      reject(err instanceof Error ? err : new Error('请先同意隐私政策'))
      return
    }
    uni.chooseImage({
      count: 1,
      sizeType: ['compressed'],
      sourceType: ['camera', 'album'],
      success: (res) => {
        const files = res.tempFiles as Array<{ path?: string; size?: number; tempFilePath?: string }>
        const first = files && files.length > 0 ? files[0] : null
        const paths = (res.tempFilePaths as string[]) || []
        const path = first?.tempFilePath || first?.path || paths[0] || ''
        if (!path) {
          reject(new Error('未选择图片'))
          return
        }
        resolve({ tempFilePath: path, size: first?.size ?? 0 })
      },
      fail: (err) => {
        reject(new Error(err?.errMsg || '选择图片失败'))
      }
    })
  })
}

/** 强制相机现拍（sourceType 仅 camera），用于破损凭证与 SFA 拜访打卡 */
export function captureCameraImage(): Promise<PickedImage> {
  return new Promise<PickedImage>((resolve, reject) => {
    try {
      assertPrivacy()
    } catch (err) {
      reject(err instanceof Error ? err : new Error('请先同意隐私政策'))
      return
    }
    uni.chooseImage({
      count: 1,
      sizeType: ['compressed'],
      sourceType: ['camera'],
      success: (res) => {
        const files = res.tempFiles as Array<{ path?: string; size?: number; tempFilePath?: string }>
        const first = files && files.length > 0 ? files[0] : null
        const paths = (res.tempFilePaths as string[]) || []
        const path = first?.tempFilePath || first?.path || paths[0] || ''
        if (!path) {
          reject(new Error('未拍摄到照片'))
          return
        }
        resolve({ tempFilePath: path, size: first?.size ?? 0 })
      },
      fail: (err) => {
        reject(new Error(err?.errMsg || '相机拍照失败'))
      }
    })
  })
}

/**
 * 按支付渠道调起端支付 SDK（条件编译隔离）：
 * - MP-WEIXIN：仅 WECHAT_JSAPI（微信小程序支付）
 * - APP-PLUS：WECHAT_APP（微信 App 支付）/ ALIPAY_APP（支付宝 App 支付）
 * - H5 及其他渠道：拒绝，引导使用对公转账
 */
export function requestNativePayment(channel: PayChannel, payParams: Record<string, string>): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    try {
      assertPrivacy()
    } catch (err) {
      reject(err instanceof Error ? err : new Error('请先同意隐私政策'))
      return
    }
    const failUnsupported = (): void => {
      reject(new Error('当前端不支持该线上支付方式，请选择对公转账'))
    }
    let dispatched = false
    // #ifdef MP-WEIXIN
    if (channel === PAY_CHANNEL.WECHAT_JSAPI) {
      dispatched = true
      uni.requestPayment({
        provider: 'wxpay',
        timeStamp: payParams.timeStamp || '',
        nonceStr: payParams.nonceStr || '',
        package: payParams.package || '',
        signType: payParams.signType || 'RSA',
        paySign: payParams.paySign || '',
        success: () => resolve(),
        fail: (err) => reject(new Error(err?.errMsg || '微信支付未完成'))
      })
    }
    // #endif
    // #ifdef APP-PLUS
    if (channel === PAY_CHANNEL.WECHAT_APP) {
      dispatched = true
      uni.requestPayment({
        provider: 'wxpay',
        orderInfo: payParams,
        success: () => resolve(),
        fail: (err) => reject(new Error(err?.errMsg || '微信 App 支付未完成'))
      })
    } else if (channel === PAY_CHANNEL.ALIPAY_APP) {
      dispatched = true
      uni.requestPayment({
        provider: 'alipay',
        orderInfo: payParams.orderStr || '',
        success: () => resolve(),
        fail: (err) => reject(new Error(err?.errMsg || '支付宝支付未完成'))
      })
    }
    // #endif
    if (!dispatched) {
      failUnsupported()
    }
  })
}

/** 微信登录获取临时 code（仅 MP-WEIXIN；调用前必须已同意隐私政策） */
export function getWechatLoginCode(): Promise<string> {
  return new Promise<string>((resolve, reject) => {
    try {
      assertPrivacy()
    } catch (err) {
      reject(err instanceof Error ? err : new Error('请先同意隐私政策'))
      return
    }
    let dispatched = false
    // #ifdef MP-WEIXIN
    dispatched = true
    uni.login({
      provider: 'weixin',
      success: (res) => {
        if (!res.code) {
          reject(new Error('未获取到微信登录凭证'))
          return
        }
        resolve(res.code)
      },
      fail: (err) => {
        reject(new Error(err?.errMsg || '微信登录失败'))
      }
    })
    // #endif
    if (!dispatched) {
      reject(new Error('微信一键登录仅支持微信小程序'))
    }
  })
}

/** 一键拨打电话（先弹系统拨号确认框） */
export function callPhone(phoneNumber: string): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    const trimmed = phoneNumber.trim()
    if (!trimmed) {
      reject(new Error('未配置联系电话'))
      return
    }
    uni.makePhoneCall({
      phoneNumber: trimmed,
      success: () => resolve(),
      fail: (err) => reject(new Error(err?.errMsg || '拨号已取消'))
    })
  })
}

/** SFA 打卡端类型：App / 微信小程序 */
export function sfaClientType(): 'APP' | 'MP_WEIXIN' {
  return isAppPlus() ? 'APP' : 'MP_WEIXIN'
}
