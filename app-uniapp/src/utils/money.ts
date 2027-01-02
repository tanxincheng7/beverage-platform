/**
 * 金额字符串工具：全链路按字符串处理，不经 parseFloat / 浮点运算。
 * 内部统一转为「分」的十进制数字串，使用字符串加减 / 长除法，避免精度丢失。
 */
const MONEY_PATTERN = /^-?\d+(\.\d{1,2})?$/

export function isValidMoneyString(value: unknown): value is string {
  return typeof value === 'string' && MONEY_PATTERN.test(value.trim())
}

/** 金额字符串 -> 带符号的「分」整数字符串（不做四舍五入，仅接受最多两位小数） */
export function toCents(amount: string | number | null | undefined): string | null {
  if (amount === null || amount === undefined) {
    return null
  }
  const raw = String(amount).trim()
  if (!MONEY_PATTERN.test(raw)) {
    return null
  }
  const negative = raw.startsWith('-')
  const unsigned = negative ? raw.slice(1) : raw
  const [integerPart, fractionPart = ''] = unsigned.split('.')
  const cents = `${integerPart}${fractionPart.padEnd(2, '0')}`.replace(/^0+(?=\d)/, '')
  if (cents === '0') {
    return '0'
  }
  return negative ? `-${cents}` : cents
}

/** 「分」整数字符串 -> 两位小数字符串 */
export function fromCents(cents: string): string {
  if (!/^-?\d+$/.test(cents)) {
    return '0.00'
  }
  const negative = cents.startsWith('-')
  const digits = (negative ? cents.slice(1) : cents).replace(/^0+(?=\d)/, '')
  const padded = digits.padStart(3, '0')
  const integerPart = padded.slice(0, padded.length - 2)
  const fractionPart = padded.slice(padded.length - 2)
  if (digits === '0') {
    return '0.00'
  }
  return `${negative ? '-' : ''}${integerPart}.${fractionPart}`
}

function compareUnsigned(a: string, b: string): number {
  const x = a.replace(/^0+(?=\d)/, '')
  const y = b.replace(/^0+(?=\d)/, '')
  if (x.length !== y.length) {
    return x.length > y.length ? 1 : -1
  }
  if (x === y) {
    return 0
  }
  return x > y ? 1 : -1
}

function addUnsigned(a: string, b: string): string {
  let i = a.length - 1
  let j = b.length - 1
  let carry = 0
  const out: string[] = []
  while (i >= 0 || j >= 0 || carry > 0) {
    const da = i >= 0 ? a.charCodeAt(i) - 48 : 0
    const db = j >= 0 ? b.charCodeAt(j) - 48 : 0
    const sum = da + db + carry
    out.push(String(sum % 10))
    carry = Math.floor(sum / 10)
    i -= 1
    j -= 1
  }
  return out.reverse().join('').replace(/^0+(?=\d)/, '') || '0'
}

/** 无符号相减 a - b，要求 a >= b */
function subUnsigned(a: string, b: string): string {
  let i = a.length - 1
  let j = b.length - 1
  let borrow = 0
  const out: string[] = []
  while (i >= 0) {
    const da = a.charCodeAt(i) - 48 - borrow
    const db = j >= 0 ? b.charCodeAt(j) - 48 : 0
    let diff = da - db
    if (diff < 0) {
      diff += 10
      borrow = 1
    } else {
      borrow = 0
    }
    out.push(String(diff))
    i -= 1
    j -= 1
  }
  return out.reverse().join('').replace(/^0+(?=\d)/, '') || '0'
}

function splitSign(cents: string): { negative: boolean; digits: string } {
  return cents.startsWith('-')
    ? { negative: true, digits: cents.slice(1) }
    : { negative: false, digits: cents }
}

/** 比较两个金额字符串：a>b 返回 1，a<b 返回 -1，相等返回 0；非法金额返回 null */
export function compareMoney(a: string | null | undefined, b: string | null | undefined): number | null {
  const ca = toCents(a)
  const cb = toCents(b)
  if (ca === null || cb === null) {
    return null
  }
  const sa = splitSign(ca)
  const sb = splitSign(cb)
  if (sa.digits === '0' && sb.digits === '0') {
    return 0
  }
  if (sa.negative !== sb.negative) {
    return sa.negative ? -1 : 1
  }
  const cmp = compareUnsigned(sa.digits, sb.digits)
  return sa.negative ? -cmp : cmp
}

/** a - b（字符串金额），无法计算时返回 '0.00' */
export function subtractMoney(a: string, b: string): string {
  const ca = toCents(a)
  const cb = toCents(b)
  if (ca === null || cb === null) {
    return '0.00'
  }
  const sa = splitSign(ca)
  const sb = splitSign(cb)
  let resultCents: string
  if (sa.negative === sb.negative) {
    const cmp = compareUnsigned(sa.digits, sb.digits)
    if (cmp >= 0) {
      resultCents = subUnsigned(sa.digits, sb.digits)
      resultCents = sa.negative ? `-${resultCents}` : resultCents
    } else {
      resultCents = subUnsigned(sb.digits, sa.digits)
      resultCents = sa.negative ? resultCents : `-${resultCents}`
    }
  } else {
    resultCents = addUnsigned(sa.digits, sb.digits)
    resultCents = sa.negative ? `-${resultCents}` : resultCents
  }
  return fromCents(resultCents)
}

export function addMoney(a: string, b: string): string {
  const ca = toCents(a)
  const cb = toCents(b)
  if (ca === null || cb === null) {
    return '0.00'
  }
  const sa = splitSign(ca)
  const sb = splitSign(cb)
  let resultCents: string
  if (sa.negative === sb.negative) {
    resultCents = addUnsigned(sa.digits, sb.digits)
    resultCents = sa.negative ? `-${resultCents}` : resultCents
  } else {
    const cmp = compareUnsigned(sa.digits, sb.digits)
    if (cmp >= 0) {
      resultCents = subUnsigned(sa.digits, sb.digits)
      resultCents = sa.negative ? `-${resultCents}` : resultCents
    } else {
      resultCents = subUnsigned(sb.digits, sa.digits)
      resultCents = sb.negative ? `-${resultCents}` : resultCents
    }
  }
  return fromCents(resultCents)
}

/** 无符号整数字符串长除法：返回商的整数部分（向下取整） */
function divideUnsigned(dividend: string, divisor: string): string {
  if (divisor === '0') {
    return '0'
  }
  let remainder = '0'
  const quotient: string[] = []
  for (let index = 0; index < dividend.length; index += 1) {
    remainder = remainder === '0' ? dividend[index] : `${remainder}${dividend[index]}`
    remainder = remainder.replace(/^0+(?=\d)/, '')
    let digit = 0
    while (compareUnsigned(remainder, divisor) >= 0) {
      remainder = subUnsigned(remainder, divisor)
      digit += 1
    }
    quotient.push(String(digit))
  }
  const result = quotient.join('').replace(/^0+(?=\d)/, '')
  return result || '0'
}

/** 百分比向下取整（如 65 表示 65%），用于额度进度条；part/total 为金额字符串 */
export function percentOf(part: string, total: string): number {
  const cp = toCents(part)
  const ct = toCents(total)
  if (cp === null || ct === null || cp.startsWith('-') || ct.startsWith('-')) {
    return 0
  }
  const totalDigits = ct.replace(/^0+(?=\d)/, '')
  if (totalDigits === '0') {
    return 0
  }
  const dividend = `${cp.replace(/^0+(?=\d)/, '')}00`
  const quotient = divideUnsigned(dividend, totalDigits)
  const percent = Number(quotient)
  return Number.isFinite(percent) ? percent : 0
}

/** 手机号脱敏：138****8888 */
export function maskPhone(phone: string | null | undefined): string {
  if (!phone) {
    return '—'
  }
  const trimmed = phone.trim()
  if (trimmed.length < 7) {
    return '****'
  }
  return `${trimmed.slice(0, 3)}****${trimmed.slice(trimmed.length - 4)}`
}

/** 校验金额输入为大于 0 的合法金额字符串（最多两位小数；不使用 parseFloat） */
export function isPositiveMoney(value: string | null | undefined): boolean {
  const trimmed = (value ?? '').trim()
  if (!isValidMoneyString(trimmed)) {
    return false
  }
  return (compareMoney(trimmed, '0.00') ?? 0) > 0
}

/** 金额字符串列表求和（全部为合法金额才返回结果，否则返回 null） */
export function sumMoney(values: Array<string | null | undefined>): string | null {
  let total = '0.00'
  for (const value of values) {
    if (value === null || value === undefined || !isValidMoneyString(value)) {
      return null
    }
    total = addMoney(total, value)
  }
  return total
}

/** 生成客户端幂等请求号（仅由时间戳与随机数字组成，不用于任何资金金额计算） */
export function generateRequestNo(prefix: string): string {
  const stamp = Date.now().toString(36).toUpperCase()
  let random = ''
  for (let i = 0; i < 4; i += 1) {
    random += Math.floor(Math.random() * 10).toString()
  }
  return `${prefix}-${stamp}-${random}`
}
