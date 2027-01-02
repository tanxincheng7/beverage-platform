/** 后端统一响应包装 ApiResult：成功 code 固定为 "0" */
export interface ApiResult<T> {
  code: string
  message: string
  data: T
  timestamp?: string
}

/**
 * 后端 19 位雪花 Long ID 在 JSON 中可能为数字（前端经 json-bigint 解析为字符串防精度丢失），
 * 也可能是小整数；统一用 string | number 表示，提交时原样回传。
 */
export type Id = string | number

export interface BatchDeleteVo {
  deleted: number
}

/** 后端标准分页响应：PageResultVo<T>（records 当前页，total 总记录数，page 从 1 开始） */
export interface PageResultVo<T> {
  records: T[]
  total: number
  page: number
  size: number
}
