import axios, { AxiosError, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import JSONBig from 'json-bigint'
import { ElMessage } from 'element-plus'
import type { ApiResult } from '@/types/api'

const TOKEN_KEY = 'beverage_admin_token'
const TOKEN_NAME_KEY = 'beverage_admin_token_name'

/**
 * 后端 19 位雪花 Long ID 以 JSON 数字输出，超出 JS Number.MAX_SAFE_INTEGER 会丢精度，
 * 前端统一用 json-bigint（storeAsString）解析：超长整数保留为字符串，普通数值仍为 number。
 * BigDecimal 金额后端本身已序列化为 JSON 字符串，前端原样展示/提交。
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

export function getStoredToken(): string {
  return localStorage.getItem(TOKEN_KEY) ?? ''
}

export function getStoredTokenName(): string {
  return localStorage.getItem(TOKEN_NAME_KEY) || 'satoken'
}

export function saveAuthToken(tokenName: string, tokenValue: string): void {
  localStorage.setItem(TOKEN_KEY, tokenValue)
  localStorage.setItem(TOKEN_NAME_KEY, tokenName || 'satoken')
}

export function clearAuthStorage(): void {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(TOKEN_NAME_KEY)
}

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE ?? '/api',
  timeout: 20000,
  transformResponse: [
    (raw: unknown) => {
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
  ]
})

http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = getStoredToken()
  if (token) {
    config.headers.set(getStoredTokenName(), token)
  }
  return config
})

let redirecting401 = false

function toastError(code: string | undefined, message: string): void {
  ElMessage.error(code ? `${message}（${code}）` : message)
}

function handleUnauthorized(): void {
  clearAuthStorage()
  if (redirecting401) {
    return
  }
  redirecting401 = true
  ElMessage.error('登录状态已失效，请重新登录')
  if (!window.location.pathname.startsWith('/login')) {
    window.location.assign('/login')
  }
  window.setTimeout(() => {
    redirecting401 = false
  }, 1500)
}

async function request<T>(config: AxiosRequestConfig): Promise<T> {
  try {
    const res = await http.request<ApiResult<T>>(config)
    const body = res.data as unknown
    if (body && typeof body === 'object' && 'code' in (body as Record<string, unknown>)) {
      const api = body as ApiResult<T>
      if (api.code === '0') {
        return api.data
      }
      throw new ApiError(api.message || '请求失败', api.code, res.status)
    }
    return body as T
  } catch (err) {
    if (err instanceof ApiError) {
      if (err.status === 401 && err.code === 'AUTH_401_001') {
        handleUnauthorized()
      } else {
        toastError(err.code, err.message)
      }
      throw err
    }
    const axiosErr = err as AxiosError<ApiResult<unknown>>
    const status = axiosErr.response?.status
    const payload = axiosErr.response?.data
    let code: string | undefined
    let message: string
    if (payload && typeof payload === 'object') {
      code = payload.code
      message = payload.message || axiosErr.message || '请求失败'
    } else {
      message = '网络异常或服务不可用，请稍后重试'
    }
    const apiErr = new ApiError(message, code, status)
    // 仅登录态失效（AUTH_401_001）才清理会话并跳登录页；登录接口密码错误（AUTH_401_002）等展示后端原文
    if (status === 401 && code === 'AUTH_401_001') {
      handleUnauthorized()
    } else {
      toastError(code, message)
    }
    throw apiErr
  }
}

export function get<T>(url: string, params?: Record<string, unknown>): Promise<T> {
  return request<T>({ method: 'GET', url, params })
}

export function post<T>(url: string, data?: unknown): Promise<T> {
  return request<T>({ method: 'POST', url, data })
}

export function put<T>(url: string, data?: unknown): Promise<T> {
  return request<T>({ method: 'PUT', url, data })
}

export function del<T>(url: string): Promise<T> {
  return request<T>({ method: 'DELETE', url })
}

export function postForm<T>(url: string, formData: FormData): Promise<T> {
  return request<T>({ method: 'POST', url, data: formData })
}

export interface DownloadResult {
  blob: Blob
  filename: string | null
}

/** 下载二进制文件（Excel 导出等）：统一处理 401/错误 JSON 响应与 Content-Disposition 文件名 */
export async function downloadBlob(url: string, params?: Record<string, unknown>): Promise<DownloadResult> {
  try {
    const res = await http.request<Blob>({
      method: 'GET',
      url,
      params,
      responseType: 'blob',
      transformResponse: [(raw: unknown) => raw]
    })
    const disposition = (res.headers['content-disposition'] as string | undefined) ?? null
    let filename: string | null = null
    if (disposition) {
      const star = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(disposition)
      if (star?.[1]) {
        try {
          filename = decodeURIComponent(star[1])
        } catch {
          filename = star[1]
        }
      } else {
        const plain = /filename\s*=\s*"?([^";]+)"?/i.exec(disposition)
        if (plain?.[1]) {
          filename = plain[1]
        }
      }
    }
    return { blob: res.data, filename }
  } catch (err) {
    const axiosErr = err as AxiosError<Blob | ApiResult<unknown>>
    const status = axiosErr.response?.status
    let code: string | undefined
    let message = '下载失败，请稍后重试'
    const data = axiosErr.response?.data
    if (data instanceof Blob) {
      try {
        const parsed = JSON.parse(await data.text()) as ApiResult<unknown>
        code = parsed.code
        message = parsed.message || message
      } catch {
        // 非 JSON 错误体
      }
    } else if (data && typeof data === 'object' && 'message' in data) {
      const api = data as ApiResult<unknown>
      code = api.code
      message = api.message || message
    }
    if (status === 401 && code === 'AUTH_401_001') {
      handleUnauthorized()
    } else {
      toastError(code, message)
    }
    throw new ApiError(message, code, status)
  }
}
