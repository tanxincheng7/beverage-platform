import { downloadBlob, type DownloadResult } from '@/utils/request'

export type ExportType =
  | 'orders'
  | 'warehouse-outbound'
  | 'store-monthly-statement'
  | 'credit-overdue-aging'
  | 'commission-payouts'

export function downloadExport(type: ExportType, startDate: string, endDate: string): Promise<DownloadResult> {
  return downloadBlob(`/v1/admin/exports/${type}`, { startDate, endDate })
}
