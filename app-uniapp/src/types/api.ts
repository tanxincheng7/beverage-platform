export type Id = string | number

export interface ApiResult<T> {
  code: string
  message: string
  data: T
  timestamp?: string
}

export interface PageResultVo<T> {
  records: T[]
  total: number
  page: number
  size: number
}

/** 提交 ID 时尽量保持 JSON 数字（短 ID），19 位雪花 ID 保持字符串，避免 JS Number 精度丢失 */
export function toPayloadId(value: Id | string): string | number {
  const raw = String(value).trim()
  if (/^\d+$/.test(raw) && raw.length <= 15) {
    return Number(raw)
  }
  return raw
}

export function isNumericId(value: string): boolean {
  return /^\d+$/.test(value.trim())
}
