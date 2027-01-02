import JSONBig from 'json-bigint'
import { API_BASE_URL } from '@/config'
import { ERROR_CODE } from '@/constants/enums'
import { clearSessionAndNotify, getToken, getTokenName, isPrivacyAccepted } from '@/utils/token'

/**
 * 后端 19 位雪花 Long ID 超出 JS Number.MAX_SAFE_INTEGER，直接 JSON.parse 会丢失精度。
 * 统一以 dataType: 'text' 取回原始 JSON 文本，再用 json-bigint({ storeAsString: true }) 解析：
 * 超长整数保留为字符串，普通数值仍为 number；金额字段后端本身输出为字符串，禁止 parseFloat 参与计算。
 */
const jsonBig = JSONBig({ storeAsString: true })

export class ApiError extends Error {
  code?: string
  status?: number

  constructor(message: string, code?: string, status?: number) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.status = status
  }
}

export interface RequestOptions {
  url: string
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  data?: unknown
  params?: Record<string, unknown>
  /** true 时不自动 toast，由调用方自行处理（如 409 价格变动弹窗、授信账户 404） */
  silent?: boolean
}

interface ApiEnvelope<T> {
  code?: string
  message?: string
  data?: T
}

function compactParams(params?: Record<string, unknown>): Record<string, unknown> | undefined {
  if (!params) {
    return undefined
  }
  const result: Record<string, unknown> = {}
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      result[key] = value
    }
  })
  return result
}

function resolveRequestUrl(path: string): string {
  if (/^https?:\/\//i.test(path)) {
    return path
  }
  const base = API_BASE_URL
  return `${base}${path}`
}

function showToast(message: string): void {
  try {
    uni.showToast({ title: message, icon: 'none', duration: 2200 })
  } catch {
    // ignore
  }
}

let redirectingLogin = false

function handleUnauthorized(): void {
  clearSessionAndNotify()
  if (redirectingLogin) {
    return
  }
  redirectingLogin = true
  showToast('登录状态已失效，请重新登录')
  uni.reLaunch({
    url: '/pages/login/index',
    complete: () => {
      setTimeout(() => {
        redirectingLogin = false
      }, 1200)
    }
  })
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

export function request<T>(options: RequestOptions): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    if (!isPrivacyAccepted()) {
      const err = new ApiError('请先阅读并同意用户隐私政策', 'PRIVACY_NOT_ACCEPTED')
      if (!options.silent) {
        showToast(err.message)
      }
      reject(err)
      return
    }
    const method = options.method ?? 'GET'
    const header: Record<string, string> = {
      'Content-Type': 'application/json'
    }
    const token = getToken()
    if (token) {
      header[getTokenName()] = token
    }
    const data = method === 'GET' ? compactParams(options.params) : options.data ?? compactParams(options.params)
    uni.request({
      url: resolveRequestUrl(options.url),
      method,
      data: data as UniApp.RequestOptions['data'],
      header,
      // 关键：禁止 uni.request 自动 JSON.parse，统一走 json-bigint 解析
      dataType: 'text',
      timeout: 20000,
      success: (res) => {
        const status = res.statusCode ?? 0
        const parsed = parseRaw(res.data) as ApiEnvelope<T> | T | null
        if (parsed && typeof parsed === 'object' && 'code' in (parsed as Record<string, unknown>)) {
          const envelope = parsed as ApiEnvelope<T>
          if (envelope.code === '0') {
            resolve(envelope.data as T)
            return
          }
          const apiErr = new ApiError(envelope.message || '请求失败', envelope.code, status)
          if (status === 401 && envelope.code === ERROR_CODE.AUTH_NOT_LOGIN) {
            handleUnauthorized()
          } else if (!options.silent) {
            showToast(apiErr.message)
          }
          reject(apiErr)
          return
        }
        if (status >= 200 && status < 300) {
          resolve(parsed as T)
          return
        }
        if (status === 401) {
          handleUnauthorized()
        }
        const apiErr = new ApiError('请求失败，请稍后重试', undefined, status)
        if (!options.silent) {
          showToast(apiErr.message)
        }
        reject(apiErr)
      },
      fail: (err) => {
        const apiErr = new ApiError(err?.errMsg ? `网络异常：${err.errMsg}` : '网络异常或服务不可用，请稍后重试')
        if (!options.silent) {
          showToast('网络异常，请检查网络后重试')
        }
        reject(apiErr)
      }
    })
  })
}

export function get<T>(url: string, params?: Record<string, unknown>, silent = false): Promise<T> {
  return request<T>({ url, method: 'GET', params, silent })
}

export function post<T>(url: string, data?: unknown, silent = false): Promise<T> {
  return request<T>({ url, method: 'POST', data, silent })
}

export function put<T>(url: string, data?: unknown, silent = false): Promise<T> {
  return request<T>({ url, method: 'PUT', data, silent })
}

export function del<T>(url: string, silent = false): Promise<T> {
  return request<T>({ url, method: 'DELETE', silent })
}
