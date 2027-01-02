import { PAY_CHANNEL } from '@/constants/enums'
import type { PayChannel } from '@/types/order'

/**
 * 端能力隔离：通过条件编译区分 APP-PLUS / MP-WEIXIN / H5。
 * 本任务不集成任何商业地图 SDK、不调用 wx.login/支付/推送/统计 SDK；定位仅使用原生 gcj02。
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
    // #ifdef H5
    reject(new Error('H5 预览不支持原生 gcj02 定位，请手动填写 gcj02 坐标'))
    // #endif
    // #ifndef H5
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
    // #endif
  })
}

export interface PickedImage {
  tempFilePath: string
  size: number
}

/** 选择本地图片（相机/相册，按需调用）；当前仅本地预览，通用 C 端上传接口待后端补齐 */
export function pickLocalImage(): Promise<PickedImage> {
  return new Promise<PickedImage>((resolve, reject) => {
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
