import type { Id } from './api'

export interface InvoiceTitleVo {
  id: Id
  storeId: Id
  userId: Id
  titleType: 'ENTERPRISE' | 'PERSONAL' | string
  titleName: string
  taxNo: string | null
  bankName: string | null
  bankAccount: string | null
  address: string | null
  phone: string | null
  email: string | null
  isDefault: number
  status: number
  createTime: string | null
  updateTime: string | null
}

export interface InvoiceTitleRequest {
  titleType: 'ENTERPRISE' | 'PERSONAL'
  titleName: string
  taxNo?: string
  bankName?: string
  bankAccount?: string
  address?: string
  phone?: string
  email?: string
  isDefault?: number
}

export interface InvoiceTitleSnapshot {
  titleType?: string
  titleName?: string
  taxNo?: string
  bankName?: string
  bankAccount?: string
  address?: string
  phone?: string
  email?: string
}

export interface InvoiceRequestVo {
  id: Id
  requestNo: string
  storeId: Id
  userId: Id
  titleId: Id
  orderIds: Id[]
  totalAmount: string
  invoiceType: 'NORMAL' | 'SPECIAL' | string
  status: string
  invoiceNo: string | null
  invoicePdfUrl: string | null
  rejectReason: string | null
  handleBy: Id | null
  handleTime: string | null
  remark: string | null
  createTime: string | null
  redInvoiceNo: string | null
  titleSnapshot: InvoiceTitleSnapshot | null
}

export interface InvoiceRequestCreateRequest {
  titleId: Id
  orderIds: Id[]
  invoiceType?: 'NORMAL' | 'SPECIAL'
  remark?: string
}
