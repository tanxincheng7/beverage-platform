import type { Id } from './api'

export interface TitleSnapshot {
  titleType?: string
  titleName?: string
  taxNo?: string | null
  bankName?: string | null
  bankAccount?: string | null
  address?: string | null
  phone?: string | null
  email?: string | null
  [key: string]: unknown
}

export interface InvoiceRequestVo {
  id: Id
  requestNo: string
  storeId: Id
  userId: Id
  titleId: Id
  orderIds: Id[]
  totalAmount: string
  invoiceType: string
  status: string
  invoiceNo: string | null
  invoicePdfUrl: string | null
  rejectReason: string | null
  handleBy: Id | null
  handleTime: string | null
  remark: string | null
  createTime: string | null
  redInvoiceNo: string | null
  titleSnapshot: TitleSnapshot | null
}
