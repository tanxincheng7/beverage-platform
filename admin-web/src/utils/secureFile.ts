import { downloadBlob } from '@/utils/request'

/** 与后端 SecureFilePreviewService 白名单一致的业务对象前缀与扩展名 */
const PREVIEW_PREFIXES = ['sfa/visits/', 'invoice/', 'store/', 'payment/', 'return/', 'delivery/']
const PREVIEW_EXTENSIONS = ['.jpg', '.jpeg', '.png', '.webp', '.pdf']
const SAFE_KEY_PATTERN = /^[A-Za-z0-9][A-Za-z0-9/_.-]*$/

export function isDirectUrl(value: string | null | undefined): boolean {
  if (!value) {
    return false
  }
  return /^https?:\/\//i.test(value) || /^data:/i.test(value)
}

/** 是否为可经 GET /api/v1/admin/files/preview 安全读取的业务对象 key */
export function isPreviewableObjectKey(value: string | null | undefined): boolean {
  if (!value || value.length > 255 || !SAFE_KEY_PATTERN.test(value)) {
    return false
  }
  if (value.includes('..')) {
    return false
  }
  const segments = value.split('/')
  if (segments.some((segment) => segment === '' || segment === '.' || segment === '..')) {
    return false
  }
  const prefixOk = PREVIEW_PREFIXES.some((prefix) => value.startsWith(prefix) && value.length > prefix.length)
  if (!prefixOk) {
    return false
  }
  const dot = value.lastIndexOf('.')
  if (dot <= 0) {
    return false
  }
  return PREVIEW_EXTENSIONS.includes(value.slice(dot).toLowerCase())
}

export function isImageObjectKey(value: string | null | undefined): boolean {
  return Boolean(value && isPreviewableObjectKey(value) && /\.(jpe?g|png|webp)$/i.test(value))
}

export function isPdfObjectKey(value: string | null | undefined): boolean {
  return Boolean(value && isPreviewableObjectKey(value) && /\.pdf$/i.test(value))
}

export function filenameOfKey(key: string): string {
  const name = key.substring(key.lastIndexOf('/') + 1)
  return name || 'file'
}

export interface SecureFileBlobResult {
  blob: Blob
  filename: string | null
}

/**
 * 带 satoken 的安全文件 Blob 拉取（axios blob，统一 401/错误处理）。
 * 严禁用裸 <img src> / <a href> 直连预览接口（Sa-Token 只认请求头令牌）。
 */
export function fetchSecureFileBlob(key: string): Promise<SecureFileBlobResult> {
  return downloadBlob('/v1/admin/files/preview', { key })
}
