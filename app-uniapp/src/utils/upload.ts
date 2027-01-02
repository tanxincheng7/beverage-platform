import JSONBig from 'json-bigint'
import { API_BASE_URL } from '@/config'
import { ERROR_CODE } from '@/constants/enums'
import { clearSessionAndNotify, getToken, getTokenName, isPrivacyAccepted } from '@/utils/token'

const jsonBig = JSONBig({ storeAsString: true })

export class UploadError extends Error {
  code?: string
  status?: number

  constructor(message: string, code?: string, status?: number) {
    super(message)
    this.name = 'UploadError'
    this.code = code
    this.status = status
  }
}

interface UploadEnvelope<T> {
  code?: string
  message?: string
  data?: T
}

function toast(message: string): void {
  try {
    uni.showToast({ title: message, icon: 'none', duration: 2200 })
  } catch {
    // ignore
  }
}

function parseRaw(raw: unknown): unknown {
  if (typeof raw !== 'string') {
    return raw
  }
  const text = raw.trim()
  if (!text) {
    return null
  }
  try {
    return jsonBig.parse(text)
  } catch {
    return raw
  }
}

let redirectingLogin = false

function handleUnauthorized(): void {
  clearSessionAndNotify()
  if (redirectingLogin) {
    return
  }
  redirectingLogin = true
  toast('登录状态已失效，请重新登录')
  uni.reLaunch({
    url: '/pages/login/index',
    complete: () => {
      setTimeout(() => {
        redirectingLogin = false
      }, 1200)
    }
  })
}

export interface MultipartUploadOptions {
  url: string
  filePath: string
  /** 表单文件字段名：普通文件上传为 file，SFA 拜访打卡为 photo */
  name?: string
  formData?: Record<string, string>
  silent?: boolean
}

/** multipart 上传（uni.uploadFile + json-bigint 解析 + 401 统一处理 + 隐私前置校验） */
export function uploadMultipart<T>(options: MultipartUploadOptions): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    if (!isPrivacyAccepted()) {
      const err = new UploadError('请先阅读并同意用户隐私政策', 'PRIVACY_NOT_ACCEPTED')
      if (!options.silent) {
        toast(err.message)
      }
      reject(err)
      return
    }
    const header: Record<string, string> = {}
    const token = getToken()
    if (token) {
      header[getTokenName()] = token
    }
    const url = /^https?:\/\//i.test(options.url) ? options.url : `${API_BASE_URL}${options.url}`
    const finishWithError = (status: number, raw: unknown): void => {
      const parsed = parseRaw(raw) as UploadEnvelope<T> | null
      const code = parsed && typeof parsed === 'object' ? parsed.code : undefined
      const message = parsed && typeof parsed === 'object' && parsed.message ? parsed.message : '上传失败，请稍后重试'
      if (status === 401 || code === ERROR_CODE.AUTH_NOT_LOGIN) {
        handleUnauthorized()
        reject(new UploadError(message, code, status))
        return
      }
      const err = new UploadError(message, code, status)
      if (!options.silent) {
        toast(message)
      }
      reject(err)
    }
    uni.uploadFile({
      url,
      filePath: options.filePath,
      name: options.name || 'file',
      header,
      formData: options.formData ?? {},
      success: (res) => {
        const status = res.statusCode ?? 0
        const parsed = parseRaw(res.data) as UploadEnvelope<T> | T | null
        if (parsed && typeof parsed === 'object' && 'code' in (parsed as Record<string, unknown>)) {
          const envelope = parsed as UploadEnvelope<T>
          if (envelope.code === '0') {
            resolve(envelope.data as T)
            return
          }
          finishWithError(status, res.data)
          return
        }
        if (status >= 200 && status < 300) {
          resolve(parsed as T)
          return
        }
        finishWithError(status, res.data)
      },
      fail: (err) => {
        const message = err?.errMsg ? `网络异常：${err.errMsg}` : '网络异常，上传失败'
        if (!options.silent) {
          toast('网络异常，上传失败')
        }
        reject(new UploadError(message))
      }
    })
  })
}

export interface UploadedFileVo {
  key: string
}

/** 受控图片上传（scene：STORE_CERT / PAYMENT_PROOF / RETURN_DAMAGE / DELIVERY_PROOF） */
export function uploadImage(scene: string, filePath: string, silent = false): Promise<UploadedFileVo> {
  return uploadMultipart<UploadedFileVo>({
    url: '/api/v1/files/upload',
    filePath,
    name: 'file',
    formData: { scene },
    silent
  })
}
