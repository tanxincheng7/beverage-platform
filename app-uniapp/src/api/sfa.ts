import { get, post } from '@/utils/request'
import { toPayloadId } from '@/types/api'
import type { Id, PageResultVo } from '@/types/api'
import type { QuoteRequest, QuoteResultVo, StoreSkuVo } from '@/types/product'
import type {
  AssistedOrderCreateRequest,
  AssistedOrderVo,
  CoordinateSubmitVo,
  SfaStoreVo,
  VisitDashboardVo,
  VisitVo
} from '@/types/sfa'
import { uploadMultipart } from '@/utils/upload'

export function listSfaStores(
  params: { keyword?: string; page?: number; size?: number } = {}
): Promise<PageResultVo<SfaStoreVo>> {
  return get<PageResultVo<SfaStoreVo>>('/api/v1/sfa/stores', { ...params })
}

export function listSfaStoreProducts(
  storeId: Id,
  params: { categoryId?: Id; keyword?: string } = {}
): Promise<StoreSkuVo[]> {
  const query: Record<string, unknown> = {}
  if (params.categoryId !== undefined && params.categoryId !== '') {
    query.categoryId = toPayloadId(params.categoryId)
  }
  if (params.keyword && params.keyword.trim()) {
    query.keyword = params.keyword.trim()
  }
  return get<StoreSkuVo[]>(
    `/api/v1/sfa/stores/${encodeURIComponent(String(storeId))}/products`,
    query
  )
}

export function quoteSfaStoreProducts(
  storeId: Id,
  payload: QuoteRequest,
  silent = false
): Promise<QuoteResultVo> {
  const items = payload.items.map((item) => ({ skuId: toPayloadId(item.skuId), qty: item.qty }))
  return post<QuoteResultVo>(
    `/api/v1/sfa/stores/${encodeURIComponent(String(storeId))}/quote`,
    { items },
    silent
  )
}

export function submitStoreCoordinate(storeId: Id, lng: string, lat: string): Promise<CoordinateSubmitVo> {
  return post<CoordinateSubmitVo>(`/api/v1/sfa/stores/${encodeURIComponent(String(storeId))}/coordinate-submit`, {
    lng,
    lat
  })
}

export interface CheckInPayload {
  storeId: Id
  lng: string
  lat: string
  coordinateSource: 'GPS' | 'MANUAL'
  clientType: 'APP' | 'MP_WEIXIN'
  abnormalReason?: string
  storeLng?: string
  storeLat?: string
  photoPath: string
}

/** SFA 拜访打卡 multipart（photo 为相机现拍文件；后端服务器加水印并校验距离/降级模式） */
export function checkInVisit(payload: CheckInPayload, silent = false): Promise<VisitVo> {
  const formData: Record<string, string> = {
    storeId: String(payload.storeId),
    lng: payload.lng,
    lat: payload.lat,
    coordinateSource: payload.coordinateSource,
    clientType: payload.clientType
  }
  if (payload.abnormalReason) {
    formData.abnormalReason = payload.abnormalReason
  }
  if (payload.storeLng !== undefined && payload.storeLng !== '') {
    formData.storeLng = payload.storeLng
  }
  if (payload.storeLat !== undefined && payload.storeLat !== '') {
    formData.storeLat = payload.storeLat
  }
  return uploadMultipart<VisitVo>({
    url: '/api/v1/sfa/visits/check-in',
    filePath: payload.photoPath,
    name: 'photo',
    formData,
    silent
  })
}

export function listMyVisits(status?: string): Promise<VisitVo[]> {
  return get<VisitVo[]>('/api/v1/sfa/visits/mine', status ? { status } : undefined)
}

export function getVisitDashboard(): Promise<VisitDashboardVo> {
  return get<VisitDashboardVo>('/api/v1/sfa/visits/dashboard')
}

export function createAssistedOrder(payload: AssistedOrderCreateRequest, silent = false): Promise<AssistedOrderVo> {
  const body: Record<string, unknown> = {
    storeId: toPayloadId(payload.storeId),
    items: payload.items.map((item) => ({ skuId: toPayloadId(item.skuId), qty: item.qty })),
    deliveryType: payload.deliveryType,
    settlementType: payload.settlementType
  }
  if (payload.payChannel) body.payChannel = payload.payChannel
  if (payload.receiverName) body.receiverName = payload.receiverName
  if (payload.receiverPhone) body.receiverPhone = payload.receiverPhone
  if (payload.receiverAddress) body.receiverAddress = payload.receiverAddress
  if (payload.remark) body.remark = payload.remark
  return post<AssistedOrderVo>('/api/v1/sfa/orders/assisted', body, silent)
}
