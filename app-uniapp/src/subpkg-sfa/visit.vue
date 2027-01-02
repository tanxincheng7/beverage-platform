<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { checkInVisit, listMyVisits, listSfaStores, submitStoreCoordinate } from '@/api/sfa'
import type { SfaStoreVo, VisitVo } from '@/types/sfa'
import { useAuthStore } from '@/stores/auth'
import { COORDINATE_SOURCE, ROLE_CODE, SFA_CLIENT_TYPE, VISIT_STATUS } from '@/constants/enums'
import { isH5, captureCameraImage, isAppPlus, requestGcj02Location, sfaClientType } from '@/utils/platform'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const isSalesman = computed(() => auth.roles.includes(ROLE_CODE.SALESMAN))
const h5 = isH5()
const clientType = sfaClientType()

// 名下归属门店列表（GET /api/v1/sfa/stores）
const storeKeyword = ref('')
const storeList = ref<SfaStoreVo[]>([])
const storeTotal = ref(0)
const storePage = ref(1)
const storePageSize = 20
const storesLoading = ref(false)
const storesLoadingMore = ref(false)
const storesError = ref('')
const store = ref<SfaStoreVo | null>(null)

const storeHasCoordinate = computed(() => Boolean(store.value?.hasCoords))

// 门店首次坐标提报
const storeCoordLng = ref('')
const storeCoordLat = ref('')
const coordSubmitting = ref(false)
const coordError = ref('')

// 打卡
const locating = ref(false)
const locationError = ref('')
const manualMode = ref(false)
const lng = ref('')
const lat = ref('')
const abnormalReason = ref('')
const photoLocal = ref('')
const capturing = ref(false)
const submitting = ref(false)
const submitError = ref('')
const visitResult = ref<VisitVo | null>(null)

// 超距异常说明弹窗
const abnormalDialogVisible = ref(false)
const abnormalDialogText = ref('')
const abnormalDialogError = ref('')

// 历史记录
const historyLoading = ref(false)
const historyError = ref('')
const history = ref<VisitVo[]>([])

const coordinateSource = computed(() => (manualMode.value ? COORDINATE_SOURCE.MANUAL : COORDINATE_SOURCE.GPS))

async function ensureLogin(): Promise<void> {
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap().catch(() => undefined)
    }
  } catch {
    // 请求层/登录跳转处理
  }
}

async function loadHistory(): Promise<void> {
  if (!isSalesman.value) return
  historyLoading.value = true
  historyError.value = ''
  try {
    history.value = await listMyVisits()
  } catch (err) {
    historyError.value = err instanceof Error ? err.message : '加载拜访记录失败'
    history.value = []
  } finally {
    historyLoading.value = false
  }
}

async function loadStores(reset = true): Promise<void> {
  if (!isSalesman.value) return
  if (reset) {
    if (storesLoading.value) return
    storesLoading.value = true
  } else {
    if (storesLoadingMore.value || storeList.value.length >= storeTotal.value) return
    storesLoadingMore.value = true
  }
  if (reset) {
    storesError.value = ''
  }
  try {
    const targetPage = reset ? 1 : storePage.value + 1
    const result = await listSfaStores({
      keyword: storeKeyword.value.trim() || undefined,
      page: targetPage,
      size: storePageSize
    })
    if (reset) {
      storeList.value = result.records
      storePage.value = 1
    } else {
      storeList.value = [...storeList.value, ...result.records]
      storePage.value = targetPage
    }
    storeTotal.value = result.total
    if (store.value) {
      const refreshed = storeList.value.find((item) => String(item.id) === String(store.value!.id))
      if (refreshed) {
        store.value = refreshed
      }
    }
  } catch (err) {
    const message = err instanceof Error ? err.message : '加载名下门店失败'
    if (reset) {
      storesError.value = message
      storeList.value = []
      storeTotal.value = 0
    } else {
      uni.showToast({ title: message, icon: 'none' })
    }
  } finally {
    storesLoading.value = false
    storesLoadingMore.value = false
  }
}

function selectStore(item: SfaStoreVo): void {
  store.value = item
  if (item.hasCoords && item.lng !== null && item.lng !== undefined && item.lat !== null && item.lat !== undefined) {
    storeCoordLng.value = String(item.lng)
    storeCoordLat.value = String(item.lat)
  } else {
    storeCoordLng.value = ''
    storeCoordLat.value = ''
  }
  coordError.value = ''
  visitResult.value = null
}

onShow(() => {
  void (async () => {
    await ensureLogin()
    if (isSalesman.value) {
      await Promise.all([loadHistory(), loadStores(true)])
    }
  })()
})

function handlePrivacyAccepted(): void {
  void ensureLogin()
  void loadHistory()
  void loadStores(true)
}

function validateCoordStr(value: string, label: string, min: number, max: number): string | null {
  const trimmed = value.trim()
  if (!trimmed) return `请填写${label}`
  if (!/^-?\d{1,3}(\.\d{1,6})?$/.test(trimmed)) return `${label}格式不合法（最多 6 位小数）`
  const num = Number(trimmed)
  if (!Number.isFinite(num) || num < min || num > max) return `${label}超出范围`
  return null
}

async function submitCoordinate(): Promise<void> {
  if (!store.value || coordSubmitting.value) return
  coordError.value = ''
  const lngErr = validateCoordStr(storeCoordLng.value, '门店经度', -180, 180)
  if (lngErr) {
    coordError.value = lngErr
    return
  }
  const latErr = validateCoordStr(storeCoordLat.value, '门店纬度', -90, 90)
  if (latErr) {
    coordError.value = latErr
    return
  }
  coordSubmitting.value = true
  try {
    await submitStoreCoordinate(store.value.id, storeCoordLng.value.trim(), storeCoordLat.value.trim())
    uni.showToast({ title: '门店坐标已提报，等待平台审核', icon: 'none' })
    await loadStores(true)
  } catch (err) {
    const apiErr = err as ApiError
    coordError.value = apiErr?.message || '坐标提报失败'
    uni.showToast({ title: coordError.value, icon: 'none', duration: 3000 })
  } finally {
    coordSubmitting.value = false
  }
}

async function acquireLocation(): Promise<void> {
  if (locating.value) return
  locating.value = true
  locationError.value = ''
  try {
    const pos = await requestGcj02Location()
    lng.value = pos.lng
    lat.value = pos.lat
    manualMode.value = false
    uni.showToast({ title: '已获取原生 gcj02 定位', icon: 'none' })
  } catch (err) {
    const message = err instanceof Error ? err.message : '定位失败'
    if (/取消|cancel/i.test(message)) {
      return
    }
    locationError.value = message
    manualMode.value = true
    uni.showToast({ title: '定位失败，可手动填写坐标并填写异常说明', icon: 'none', duration: 2600 })
  } finally {
    locating.value = false
  }
}

function switchToManual(): void {
  manualMode.value = true
  locationError.value = ''
}

function switchToGps(): void {
  if (h5) {
    uni.showToast({ title: 'H5 不支持原生 gcj02 定位，请使用 App 或小程序', icon: 'none' })
    return
  }
  manualMode.value = false
  locationError.value = ''
}

async function takePhoto(): Promise<void> {
  if (capturing.value) return
  capturing.value = true
  try {
    const picked = await captureCameraImage()
    photoLocal.value = picked.tempFilePath
  } catch (err) {
    const message = err instanceof Error ? err.message : '拍照失败'
    if (!/cancel|取消/i.test(message)) {
      uni.showToast({ title: message, icon: 'none' })
    }
  } finally {
    capturing.value = false
  }
}

function isDistanceOrReasonError(message: string): boolean {
  return /超距|超出.*距离|距离.*阈值|异常说明|填写异常/.test(message)
}

async function submitCheckIn(): Promise<void> {
  if (submitting.value) return
  if (h5) {
    uni.showToast({ title: '请在 App 或微信小程序内完成拜访打卡', icon: 'none' })
    return
  }
  if (!store.value) {
    uni.showToast({ title: '请先选择归属门店', icon: 'none' })
    return
  }
  const lngErr = validateCoordStr(lng.value, '定位经度', -180, 180)
  if (lngErr) {
    uni.showToast({ title: lngErr, icon: 'none' })
    return
  }
  const latErr = validateCoordStr(lat.value, '定位纬度', -90, 90)
  if (latErr) {
    uni.showToast({ title: latErr, icon: 'none' })
    return
  }
  if (!photoLocal.value) {
    uni.showToast({ title: '请先使用相机现拍门店照片', icon: 'none' })
    return
  }
  if (manualMode.value && !abnormalReason.value.trim()) {
    uni.showToast({ title: '手动定位/降级打卡必须填写异常说明', icon: 'none' })
    return
  }
  let storeLng: string | undefined
  let storeLat: string | undefined
  if (!storeHasCoordinate.value) {
    const slngErr = validateCoordStr(storeCoordLng.value, '门店经度', -180, 180)
    if (slngErr) {
      uni.showToast({ title: `门店暂无坐标：${slngErr}（可先填写首次坐标提报）`, icon: 'none' })
      return
    }
    const slatErr = validateCoordStr(storeCoordLat.value, '门店纬度', -90, 90)
    if (slatErr) {
      uni.showToast({ title: `门店暂无坐标：${slatErr}`, icon: 'none' })
      return
    }
    storeLng = storeCoordLng.value.trim()
    storeLat = storeCoordLat.value.trim()
  }
  submitting.value = true
  submitError.value = ''
  try {
    const result = await checkInVisit(
      {
        storeId: store.value.id,
        lng: lng.value.trim(),
        lat: lat.value.trim(),
        coordinateSource: coordinateSource.value as 'GPS' | 'MANUAL',
        clientType:
          clientType === SFA_CLIENT_TYPE.APP ? SFA_CLIENT_TYPE.APP : SFA_CLIENT_TYPE.MP_WEIXIN,
        abnormalReason: abnormalReason.value.trim() || undefined,
        storeLng,
        storeLat,
        photoPath: photoLocal.value
      },
      true
    )
    visitResult.value = result
    photoLocal.value = ''
    abnormalReason.value = ''
    uni.showToast({ title: '拜访打卡成功', icon: 'none' })
    await loadHistory()
  } catch (err) {
    const apiErr = err as ApiError
    const message = apiErr?.message || '打卡失败'
    submitError.value = message
    if (isDistanceOrReasonError(message)) {
      abnormalDialogText.value = abnormalReason.value
      abnormalDialogError.value = ''
      abnormalDialogVisible.value = true
    } else if (/APP_ONLY|仅允许.*App|前往 App|App 打卡/i.test(message)) {
      uni.showModal({
        title: '请前往 App 打卡',
        content: `${message}。当前定位模式限制小程序/手动降级打卡，请使用 App 端完成拜访打卡。`,
        showCancel: false,
        confirmText: '我知道了'
      })
    } else {
      uni.showToast({ title: message, icon: 'none', duration: 3000 })
    }
  } finally {
    submitting.value = false
  }
}

function confirmAbnormalDialog(): void {
  if (!abnormalDialogText.value.trim()) {
    abnormalDialogError.value = '异常说明不能为空'
    return
  }
  abnormalReason.value = abnormalDialogText.value.trim()
  abnormalDialogVisible.value = false
  void submitCheckIn()
}

function closeAbnormalDialog(): void {
  abnormalDialogVisible.value = false
}

function sourceLabel(source: string): string {
  if (source === COORDINATE_SOURCE.GPS) return '原生 GPS（gcj02）'
  if (source === COORDINATE_SOURCE.MANUAL) return '手动选点/降级（MANUAL）'
  return source
}

function visitStatusLabel(status: string): string {
  if (status === VISIT_STATUS.NORMAL) return '正常打卡'
  if (status === VISIT_STATUS.PENDING_REVIEW) return '待审核'
  if (status === VISIT_STATUS.APPROVED) return '已通过'
  if (status === VISIT_STATUS.REJECTED) return '已驳回'
  return statusLabel(status)
}

function distanceText(item: VisitVo): string {
  if (item.distanceM === null || item.distanceM === undefined) return '—'
  return `${item.distanceM} 米${item.thresholdM ? ` / 阈值 ${item.thresholdM} 米` : ''}`
}
</script>

<template>
  <view class="page visit-page">
    <view v-if="!isSalesman" class="card role-block">
      <view class="role-block__title">仅业务员（SALESMAN）可使用拜访打卡</view>
      <view class="muted">当前账号未具备业务员角色，无法查看打卡与门店坐标提报功能。</view>
    </view>

    <template v-else>
      <view v-if="h5" class="card h5-banner">
        <view class="strong">H5 预览不支持拜访打卡</view>
        <view class="muted">
          定位（gcj02）与相机现拍能力仅在 App / 微信小程序可用；请使用 App 或微信小程序完成拜访打卡。
        </view>
      </view>

      <!-- 归属门店选择（下拉/列表） -->
      <view class="card visit-section">
        <view class="visit-section__title">1. 选择归属门店</view>
        <view class="visit-section__hint">
          仅展示本人名下负责门店（支持门店名称/编号搜索，分页加载）；请先选择门店后再打卡。
        </view>
        <view class="visit-lookup">
          <input
            v-model="storeKeyword"
            class="visit-input visit-lookup__input"
            maxlength="64"
            placeholder="搜索门店名称 / 编号"
            confirm-type="search"
            @confirm="loadStores(true)"
          />
          <view class="btn-primary visit-lookup__btn" :class="{ 'is-disabled': storesLoading }" @tap="loadStores(true)">
            <text>{{ storesLoading ? '查询中…' : '搜索' }}</text>
          </view>
        </view>
        <view v-if="storesError" class="visit-error">{{ storesError }}</view>
        <view v-else-if="storesLoading && storeList.length === 0" class="muted visit-store-empty">正在加载名下门店…</view>
        <view v-else-if="storeList.length === 0" class="muted visit-store-empty">暂无名下门店</view>
        <view v-else class="store-list">
          <view
            v-for="item in storeList"
            :key="String(item.id)"
            class="store-option"
            :class="{ 'is-active': store && String(store.id) === String(item.id) }"
            @tap="selectStore(item)"
          >
            <view class="store-option__main">
              <view class="store-option__name ellipsis">{{ item.storeName }}</view>
              <view class="store-option__meta">
                <text class="num">{{ item.storeNo }}</text>
                <text v-if="item.provinceName || item.cityName"> · {{ item.provinceName || '' }}{{ item.cityName || '' }}</text>
                <text> · {{ item.hasCoords ? '已录坐标' : '待录坐标' }}</text>
              </view>
            </view>
            <StatusBadge :status="item.authStatus" :label="statusLabel(item.authStatus)" />
          </view>
        </view>
        <view v-if="storeList.length > 0 && storeList.length < storeTotal" class="btn-ghost store-more" :class="{ 'is-disabled': storesLoadingMore }" @tap="loadStores(false)">
          <text>{{ storesLoadingMore ? '加载中…' : `加载更多（${storeList.length}/${storeTotal}）` }}</text>
        </view>
        <view v-if="store" class="store-card">
          <view class="store-card__name">{{ store.storeName }}</view>
          <view class="store-card__meta">
            <text class="num">门店编号 {{ store.storeNo }}</text>
            <text> · ID {{ store.id }}</text>
            <text> · {{ statusLabel(store.authStatus) }}</text>
          </view>
          <view class="store-card__meta">
            <text>{{ store.provinceName || '' }}{{ store.cityName || '' }}{{ store.address || '' }}</text>
          </view>
          <view class="store-card__coord">
            <text v-if="storeHasCoordinate" class="num">
              门店坐标（gcj02）：{{ store.lng }}, {{ store.lat }}
            </text>
            <text v-else class="store-card__coord--missing">门店暂无坐标，请在下方“首次提报门店坐标”补录</text>
          </view>
        </view>
      </view>

      <!-- 首次提报门店坐标 -->
      <view v-if="store" class="card visit-section">
        <view class="visit-section__title">门店坐标（gcj02）</view>
        <view class="visit-section__hint">
          门店已有坐标时无需重复提报（已锁定坐标重复提报会被后端拦截 409）；门店无坐标时可填写并提交首次坐标提报，审核通过前打卡需携带门店坐标。
        </view>
        <view class="coord-row">
          <view class="coord-field">
            <text class="coord-field__label">门店经度</text>
            <input v-model="storeCoordLng" class="visit-input" type="digit" maxlength="12" placeholder="如 121.550000" />
          </view>
          <view class="coord-field">
            <text class="coord-field__label">门店纬度</text>
            <input v-model="storeCoordLat" class="visit-input" type="digit" maxlength="12" placeholder="如 29.880000" />
          </view>
        </view>
        <view v-if="coordError" class="visit-error">{{ coordError }}</view>
        <view class="btn-ghost coord-submit" :class="{ 'is-disabled': coordSubmitting }" @tap="submitCoordinate">
          <text>{{ coordSubmitting ? '提报中…' : '首次提报门店坐标' }}</text>
        </view>
      </view>

      <!-- 打卡区 -->
      <view v-if="store" class="card visit-section">
        <view class="visit-section__title">2. 定位与相机现拍打卡</view>
        <view class="visit-section__hint">
          定位统一使用原生 gcj02（不集成任何商业地图 SDK）；照片必须使用相机现拍，由后端服务器加水印并记录服务器打卡时间；同日同店重复打卡由后端幂等返回首次记录。
          {{ isAppPlus() ? '当前为 App 端（clientType=APP）。' : '当前为微信小程序端（clientType=MP_WEIXIN）。' }}
        </view>

        <view class="locate-actions">
          <view class="btn-primary locate-btn" :class="{ 'is-disabled': locating }" @tap="acquireLocation">
            <text>{{ locating ? '定位中…' : '获取当前定位（gcj02）' }}</text>
          </view>
          <view class="locate-switch">
            <text
              class="locate-switch__item"
              :class="{ 'is-active': !manualMode }"
              @tap="switchToGps"
            >
              GPS 定位
            </text>
            <text
              class="locate-switch__item"
              :class="{ 'is-active': manualMode }"
              @tap="switchToManual"
            >
              手动填写（MANUAL）
            </text>
          </view>
        </view>

        <view v-if="locationError" class="visit-warning">
          定位失败：{{ locationError }}。已降级为手动填写模式，请填写 gcj02 坐标与异常说明；如提示 APP_ONLY 或仅 App 可打卡，请前往 App 端完成打卡。
        </view>

        <view class="coord-row">
          <view class="coord-field">
            <text class="coord-field__label">打卡经度（gcj02）<text class="visit-required">*</text></text>
            <input
              v-model="lng"
              class="visit-input"
              type="digit"
              maxlength="12"
              placeholder="经度"
              @input="manualMode = true"
            />
          </view>
          <view class="coord-field">
            <text class="coord-field__label">打卡纬度（gcj02）<text class="visit-required">*</text></text>
            <input
              v-model="lat"
              class="visit-input"
              type="digit"
              maxlength="12"
              placeholder="纬度"
              @input="manualMode = true"
            />
          </view>
        </view>
        <view class="coord-source-tip">
          当前坐标来源：{{ coordinateSource }}{{ manualMode ? '（降级模式将进入待审核，且必须填写异常说明）' : '' }}
        </view>

        <view class="photo-block">
          <view class="photo-block__label">门店打卡照片（相机现拍）<text class="visit-required">*</text></view>
          <view v-if="photoLocal" class="photo-preview" @tap="takePhoto">
            <image class="photo-preview__img" :src="photoLocal" mode="aspectFill" />
            <view class="photo-preview__retake">重新拍照</view>
          </view>
          <view v-else class="photo-add" @tap="takePhoto">
            <text class="photo-add__plus">+</text>
            <text class="photo-add__text">{{ capturing ? '打开相机中…' : '点击相机现拍照片' }}</text>
          </view>
          <view class="muted photo-tip">仅允许现拍（sourceType=camera），不支持从相册选取；水印时间由后端服务器生成。</view>
        </view>

        <view class="reason-field">
          <text class="reason-field__label">
            异常说明{{ manualMode ? '' : '（超距时必填）' }}
            <text v-if="manualMode" class="visit-required">*</text>
          </text>
          <textarea
            v-model="abnormalReason"
            class="visit-textarea"
            maxlength="450"
            :placeholder="manualMode ? '手动定位/降级打卡必须填写异常说明' : '如定位超出允许范围，请填写超距原因（后端要求时会在弹窗中提示补充）'"
            auto-height
          />
        </view>

        <view v-if="submitError && !abnormalDialogVisible" class="visit-error">{{ submitError }}</view>

        <view class="btn-primary visit-submit" :class="{ 'is-disabled': submitting || h5 }" @tap="submitCheckIn">
          <text>{{ submitting ? '打卡提交中…' : h5 ? '请在 App / 小程序内打卡' : '提交拜访打卡' }}</text>
        </view>
      </view>

      <!-- 打卡结果 -->
      <view v-if="visitResult" class="card visit-result">
        <view class="visit-result__head">
          <text class="visit-result__title">本次打卡结果</text>
          <StatusBadge :status="visitResult.status" :label="visitStatusLabel(visitResult.status)" />
        </view>
        <view class="visit-result__row">
          <text class="visit-result__label">门店 ID</text>
          <text class="visit-result__value num">{{ visitResult.storeId }}</text>
        </view>
        <view class="visit-result__row">
          <text class="visit-result__label">服务器打卡时间</text>
          <text class="visit-result__value">{{ visitResult.punchTime || '—' }}</text>
        </view>
        <view class="visit-result__row">
          <text class="visit-result__label">水印时间</text>
          <text class="visit-result__value">{{ visitResult.watermarkedAt || '—' }}</text>
        </view>
        <view class="visit-result__row">
          <text class="visit-result__label">坐标来源</text>
          <text class="visit-result__value">{{ sourceLabel(visitResult.coordinateSource) }}</text>
        </view>
        <view class="visit-result__row">
          <text class="visit-result__label">打卡距离</text>
          <text class="visit-result__value num">{{ distanceText(visitResult) }}</text>
        </view>
        <view v-if="visitResult.abnormalReason" class="visit-result__row">
          <text class="visit-result__label">异常说明</text>
          <text class="visit-result__value">{{ visitResult.abnormalReason }}</text>
        </view>
        <view v-if="visitResult.photoUrl" class="visit-result__row">
          <text class="visit-result__label">水印照片</text>
          <text class="visit-result__value visit-result__key num">{{ visitResult.photoUrl }}</text>
        </view>
      </view>

      <!-- 历史拜访 -->
      <view class="card visit-section">
        <view class="visit-section__head">
          <text class="visit-section__title">我的拜访记录</text>
          <text class="visit-section__refresh" @tap="loadHistory">{{ historyLoading ? '刷新中…' : '刷新' }}</text>
        </view>
        <view v-if="historyError" class="visit-error">{{ historyError }}</view>
        <view v-else-if="historyLoading && history.length === 0" class="muted visit-history-empty">正在加载…</view>
        <view v-else-if="history.length === 0" class="muted visit-history-empty">暂无拜访记录</view>
        <view v-else>
          <view v-for="item in history" :key="String(item.id)" class="history-item">
            <view class="history-item__head">
              <text class="history-item__title">门店 {{ item.storeId }} · {{ item.punchTime || '—' }}</text>
              <StatusBadge :status="item.status" :label="visitStatusLabel(item.status)" />
            </view>
            <view class="history-item__meta">
              <text>{{ sourceLabel(item.coordinateSource) }}</text>
              <text> · 距离 {{ distanceText(item) }}</text>
            </view>
            <view v-if="item.abnormalReason" class="history-item__meta">
              异常说明：{{ item.abnormalReason }}
            </view>
            <view v-if="item.photoUrl" class="history-item__meta history-item__key">
              照片对象 key：{{ item.photoUrl }}（受控存储）
            </view>
          </view>
        </view>
      </view>
    </template>

    <!-- 超距/异常说明必填弹窗 -->
    <view v-if="abnormalDialogVisible" class="abnormal-mask" @touchmove.stop.prevent>
      <view class="abnormal-dialog">
        <view class="abnormal-dialog__title">请填写异常说明</view>
        <view class="abnormal-dialog__desc">
          后端校验提示：{{ submitError || '打卡超出允许距离阈值或需补充异常说明' }}。请填写具体原因（必填，最多 450 字）后重新提交。
        </view>
        <textarea
          v-model="abnormalDialogText"
          class="abnormal-dialog__textarea"
          maxlength="450"
          placeholder="例如：门店临时卸货点变更 / 定位偏差等"
          auto-height
        />
        <view v-if="abnormalDialogError" class="visit-error">{{ abnormalDialogError }}</view>
        <view class="abnormal-dialog__actions">
          <view class="abnormal-dialog__btn abnormal-dialog__btn--ghost" @tap="closeAbnormalDialog">
            <text>取消</text>
          </view>
          <view class="abnormal-dialog__btn abnormal-dialog__btn--primary" @tap="confirmAbnormalDialog">
            <text>填写完成并重新提交</text>
          </view>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.visit-page {
  padding: 20rpx $page-pad 64rpx;
}

.role-block {
  margin-top: 40rpx;
  padding: 40rpx 28rpx;
  text-align: center;
}

.role-block__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.h5-banner {
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  color: $amber-700;
  line-height: 1.6;
  margin-bottom: 16rpx;
}

.visit-section {
  margin-bottom: 16rpx;
}

.visit-section__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.visit-section__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 10rpx;
}

.visit-section__head .visit-section__title {
  margin-bottom: 0;
}

.visit-section__refresh {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 8rpx;
  color: $brand-600;
  font-size: $fs-sm;
}

.visit-section__hint {
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
  margin-bottom: 14rpx;
}

.visit-lookup {
  display: flex;
  gap: 12rpx;
  align-items: center;
}

.visit-lookup__input {
  flex: 1;
  min-width: 0;
}

.visit-lookup__btn {
  flex-shrink: 0;
  min-height: $hit-min;
  height: $hit-min;
  padding: 0 28rpx;
  font-size: $fs-sm;
}

.visit-input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
  width: 100%;
}

.visit-textarea {
  width: 100%;
  min-height: 140rpx;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
  line-height: 1.5;
}

.visit-error {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.visit-warning {
  margin-top: 12rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $amber-50;
  border: 2rpx solid $amber-500;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.visit-required {
  color: $danger-500;
}

.store-card {
  margin-top: 16rpx;
  padding: 20rpx;
  border-radius: $r-md;
  background: $brand-50;
  border: 2rpx solid $brand-200;
}

.store-card__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.store-card__meta {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
}

.store-card__coord {
  margin-top: 10rpx;
  font-size: $fs-sm;
  color: $brand-700;
}

.store-card__coord--missing {
  color: $danger-700;
}

.coord-row {
  display: flex;
  gap: 16rpx;
}

.coord-field {
  flex: 1;
  min-width: 0;
}

.coord-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.coord-submit {
  margin-top: 16rpx;
}

.locate-actions {
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}

.locate-btn {
  width: 100%;
}

.locate-switch {
  display: flex;
  gap: 16rpx;
}

.locate-switch__item {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-sm;
  color: $text-3;
}

.locate-switch__item.is-active {
  border-color: $brand-600;
  background: $brand-50;
  color: $brand-700;
  font-weight: $fw-semibold;
}

.coord-source-tip {
  margin-top: 10rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.photo-block {
  margin-top: 20rpx;
}

.photo-block__label {
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 10rpx;
}

.photo-add {
  width: 220rpx;
  height: 220rpx;
  border-radius: $r-md;
  border: 2rpx dashed $border-strong;
  background: $gray-50;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8rpx;
}

.photo-add__plus {
  font-size: 56rpx;
  color: $brand-600;
  line-height: 1;
}

.photo-add__text {
  font-size: $fs-sm;
  color: $text-3;
}

.photo-preview {
  width: 240rpx;
  height: 240rpx;
  border-radius: $r-md;
  overflow: hidden;
  position: relative;
  border: 2rpx solid $border-subtle;
}

.photo-preview__img {
  width: 100%;
  height: 100%;
}

.photo-preview__retake {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 52rpx;
  background: rgba(14, 20, 28, 0.65);
  color: $gray-0;
  font-size: $fs-aux;
  display: flex;
  align-items: center;
  justify-content: center;
}

.photo-tip {
  margin-top: 10rpx;
  line-height: 1.5;
}

.reason-field {
  margin-top: 20rpx;
}

.reason-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.visit-submit {
  margin-top: 20rpx;
}

.visit-result {
  margin-bottom: 16rpx;
  border: 2rpx solid $brand-200;
}

.visit-result__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10rpx;
}

.visit-result__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.visit-result__row {
  display: flex;
  align-items: flex-start;
  gap: 16rpx;
  padding: 10rpx 0;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-base;
}

.visit-result__label {
  width: 190rpx;
  flex-shrink: 0;
  font-size: $fs-sm;
  color: $text-4;
}

.visit-result__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.visit-result__key {
  font-size: $fs-aux;
  color: $text-3;
}

.visit-history-empty {
  padding: 20rpx 0;
  text-align: center;
}

.history-item {
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.history-item__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.history-item__title {
  font-size: $fs-base;
  color: $text-1;
  font-weight: $fw-medium;
  flex: 1;
  min-width: 0;
}

.history-item__meta {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
}

.history-item__key {
  font-size: $fs-aux;
  color: $text-4;
  word-break: break-all;
}

.abnormal-mask {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 600;
  background: rgba(14, 20, 28, 0.55);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 32rpx;
}

.abnormal-dialog {
  width: 100%;
  background: $bg-surface;
  border-radius: $r-lg;
  padding: 28rpx 24rpx;
  box-shadow: $shadow-lg;
}

.abnormal-dialog__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  text-align: center;
}

.abnormal-dialog__desc {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.6;
}

.abnormal-dialog__textarea {
  margin-top: 16rpx;
  width: 100%;
  min-height: 160rpx;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-strong;
  font-size: $fs-base;
  color: $text-1;
  line-height: 1.5;
}

.abnormal-dialog__actions {
  margin-top: 20rpx;
  display: flex;
  gap: 16rpx;
}

.abnormal-dialog__btn {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

.abnormal-dialog__btn--ghost {
  background: $gray-100;
  color: $text-2;
}

.abnormal-dialog__btn--primary {
  background: $brand-600;
  color: $gray-0;
}

.visit-store-empty {
  padding: 16rpx 0;
  text-align: center;
}

.store-list {
  max-height: 520rpx;
  overflow-y: auto;
  margin-top: 12rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
}

.store-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  min-height: $hit-min;
  padding: 16rpx 20rpx;
  border-bottom: 2rpx solid $border-subtle;
  background: $bg-surface;
}

.store-option:last-child {
  border-bottom: 0;
}

.store-option.is-active {
  background: $brand-50;
  border-left: 4rpx solid $brand-600;
}

.store-option__main {
  flex: 1;
  min-width: 0;
}

.store-option__name {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.store-option__meta {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.store-more {
  margin-top: 14rpx;
}

</style>
