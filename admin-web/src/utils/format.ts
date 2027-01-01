/**
 * 展示辅助：金额字段一律原样字符串展示/提交，绝不使用 parseFloat 参与计算。
 */
export function text(value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  return String(value)
}

export function money(value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  return String(value)
}

export function idText(value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  return String(value)
}

/** 校验金额字符串：非负且最多两位小数（仅校验格式，不做浮点换算） */
export function isValidMoney(value: string, allowZero = false): boolean {
  const trimmed = value.trim()
  if (!/^\d+(\.\d{1,2})?$/.test(trimmed)) {
    return false
  }
  if (!allowZero && /^0+(\.0{1,2})?$/.test(trimmed)) {
    return false
  }
  return true
}

/** 校验 ID 字符串：仅数字（雪花 ID 可能超长，按字符串提交给后端） */
export function isValidId(value: string): boolean {
  return /^\d+$/.test(value.trim())
}

export function splitIds(raw: string): string[] {
  return raw
    .split(/[,，\s]+/)
    .map((item) => item.trim())
    .filter((item) => item.length > 0)
}

/**
 * 提交 ID 时尽量保持 JSON 数字（短 ID 如 9301），超过安全整数范围的雪花 ID 以字符串提交，
 * 避免 JS Number 精度丢失；后端 Jackson Long 反序列化同时接受数字与数字字符串。
 */
export function toPayloadId(value: string | number): string | number {
  const raw = String(value).trim()
  if (/^\d+$/.test(raw) && raw.length <= 15) {
    return Number(raw)
  }
  return raw
}
