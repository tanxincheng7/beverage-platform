<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { applyStore, getStoreDetail, updateStore } from '@/api/customer'
import type { StoreApplyRequest, StoreUpdateRequest } from '@/types/auth'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { COORDINATE_SYSTEM, STORE_AUTH_STATUS, UPLOAD_SCENE } from '@/constants/enums'
import { pickLocalImage, requestGcj02Location } from '@/utils/platform'
import { uploadImage } from '@/utils/upload'
import { CITIES, PROVINCES } from '@/utils/regions'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()

const loading = ref(true)
const submitting = ref(false)
const locating = ref(false)
const uploadingKind = ref<'' | 'storefront' | 'license'>('')
const existingMode = ref(false)
const existingStoreId = ref('')
const initialized = ref(false)

const form = reactive({
  storeName: '',
  contactName: '',
  contactPhone: '',
  provinceCode: '',
  cityCode: '',
  districtName: '',
  address: '',
  lng: '',
  lat: '',
  storefrontUrl: '',
  licenseUrl: ''
})

const storefrontLocal = ref('')
const licenseLocal = ref('')
const existingAuthStatus = ref('')
const existingAuthRemark = ref('')
const existingRegionText = ref('')
const existingCoordinateText = ref('')

const provinceNames = computed(() => PROVINCES.map((p) => p.name))
const provinceIndex = computed(() => {
  const idx = PROVINCES.findIndex((p) => p.code === form.provinceCode)
  return idx >= 0 ? idx : 0
})
const cityOptions = computed(() => CITIES[form.provinceCode] ?? [])
const cityNames = computed(() => cityOptions.value.map((c) => c.name))
const cityIndex = computed(() => {
  const idx = cityOptions.value.findIndex((c) => c.code === form.cityCode)
  return idx >= 0 ? idx : 0
})

const canEdit = computed(() => !existingMode.value || auth.isOwner)

const authStatusText = computed(() => {
  if (existingAuthStatus.value === STORE_AUTH_STATUS.APPROVED) return '已认证'
  if (existingAuthStatus.value === STORE_AUTH_STATUS.PENDING) return '审核中'
  if (existingAuthStatus.value === STORE_AUTH_STATUS.REJECTED) return '已驳回'
  return '未提交'
})

const isImageUrl = (value: string): boolean => /^https?:\/\//i.test(value)

async function openStoreImage(kind: 'storefront' | 'license'): Promise<void> {
  if (!canEdit.value) {
    uni.showToast({ title: '仅门店主账号（OWNER）可修改门店资料', icon: 'none' })
    return
  }
  if (uploadingKind.value) {
    return
  }
  uploadingKind.value = kind
  try {
    const picked = await pickLocalImage()
    // 选择后立即调用受控上传接口（scene=STORE_CERT），成功后将对象 key 回填表单
    const uploaded = await uploadImage(UPLOAD_SCENE.STORE_CERT, picked.tempFilePath)
    if (kind === 'storefront') {
      storefrontLocal.value = picked.tempFilePath
      form.storefrontUrl = uploaded.key
    } else {
      licenseLocal.value = picked.tempFilePath
      form.licenseUrl = uploaded.key
    }
    uni.showToast({ title: '图片上传成功', icon: 'none' })
  } catch (err) {
    const message = err instanceof Error ? err.message : '上传图片失败'
    if (!/cancel/i.test(message)) {
      uni.showToast({ title: message, icon: 'none' })
    }
  } finally {
    uploadingKind.value = ''
  }
}

async function locate(): Promise<void> {
  if (locating.value) {
    return
  }
  locating.value = true
  try {
    const pos = await requestGcj02Location()
    form.lng = pos.lng
    form.lat = pos.lat
    uni.showToast({ title: '已获取 gcj02 坐标', icon: 'none' })
  } catch (err) {
    uni.showToast({ title: err instanceof Error ? err.message : '定位失败，可手动填写坐标', icon: 'none' })
  } finally {
    locating.value = false
  }
}

function onProvinceChange(event: { detail: { value: number | string } }): void {
  const index = Number(event.detail.value)
  const province = PROVINCES[index]
  if (!province) {
    return
  }
  form.provinceCode = province.code
  const cities = CITIES[province.code] ?? []
  form.cityCode = cities.length > 0 ? cities[0].code : ''
}

function onCityChange(event: { detail: { value: number | string } }): void {
  const index = Number(event.detail.value)
  const city = cityOptions.value[index]
  if (city) {
    form.cityCode = city.code
  }
}

async function initPage(): Promise<void> {
  loading.value = true
  try {
    await auth.ensureReady()
    if (auth.storeContext) {
      existingMode.value = true
      existingStoreId.value = String(auth.storeContext.currentStoreId)
      const detail = await getStoreDetail(auth.storeContext.currentStoreId)
      form.storeName = detail.storeName
      form.contactName = detail.contactName ?? ''
      form.contactPhone = detail.contactPhone
      form.address = detail.address
      form.provinceCode = detail.provinceCode
      form.cityCode = detail.cityCode
      form.districtName = detail.districtName ?? ''
      form.lng = detail.lng === null || detail.lng === undefined ? '' : String(detail.lng)
      form.lat = detail.lat === null || detail.lat === undefined ? '' : String(detail.lat)
      form.storefrontUrl = detail.storefrontUrl ?? ''
      form.licenseUrl = detail.licenseUrl ?? ''
      existingAuthStatus.value = detail.authStatus
      existingAuthRemark.value = detail.authRemark ?? ''
      existingRegionText.value = [detail.provinceName, detail.cityName, detail.districtName]
        .filter((item) => Boolean(item))
        .join(' ')
      existingCoordinateText.value =
        detail.lng !== null && detail.lat !== null ? `${detail.lng}, ${detail.lat}（gcj02）` : '未填写'
    } else {
      existingMode.value = false
      if (auth.user) {
        form.contactName = auth.user.nickname ?? ''
      }
    }
    initialized.value = true
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

onShow(() => {
  if (!initialized.value) {
    void initPage()
  }
})

function handlePrivacyAccepted(): void {
  if (!initialized.value) {
    void initPage()
  }
}

function validateCommon(): string | null {
  if (!form.storeName.trim()) {
    return '请填写门店名称'
  }
  if (!form.contactPhone.trim()) {
    return '请填写联系电话'
  }
  if (form.contactPhone.trim().length > 20) {
    return '联系电话不能超过 20 位'
  }
  if (!form.address.trim()) {
    return '请填写详细地址'
  }
  return null
}

function validateCoordinate(value: string, name: string, min: number, max: number): string | null {
  const trimmed = value.trim()
  if (!trimmed) {
    return `请填写${name}`
  }
  if (!/^-?\d{1,3}(\.\d{1,6})?$/.test(trimmed)) {
    return `${name}格式不合法（最多 6 位小数）`
  }
  const numeric = Number(trimmed)
  if (!Number.isFinite(numeric) || numeric < min || numeric > max) {
    return `${name}超出范围`
  }
  return null
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  if (existingMode.value && !canEdit.value) {
    uni.showToast({ title: '仅门店主账号（OWNER）可修改门店资料', icon: 'none' })
    return
  }
  const commonError = validateCommon()
  if (commonError) {
    uni.showToast({ title: commonError, icon: 'none' })
    return
  }
  if (!existingMode.value) {
    if (!form.provinceCode || !form.cityCode) {
      uni.showToast({ title: '请选择省份与城市', icon: 'none' })
      return
    }
    const lngError = validateCoordinate(form.lng, '经度', -180, 180)
    if (lngError) {
      uni.showToast({ title: lngError, icon: 'none' })
      return
    }
    const latError = validateCoordinate(form.lat, '纬度', -90, 90)
    if (latError) {
      uni.showToast({ title: latError, icon: 'none' })
      return
    }
  }

  submitting.value = true
  try {
    if (existingMode.value) {
      const payload: StoreUpdateRequest = {
        storeName: form.storeName.trim(),
        contactName: form.contactName.trim() || undefined,
        contactPhone: form.contactPhone.trim(),
        address: form.address.trim()
      }
      if (form.storefrontUrl.trim()) {
        payload.storefrontUrl = form.storefrontUrl.trim()
      }
      if (form.licenseUrl.trim()) {
        payload.licenseUrl = form.licenseUrl.trim()
      }
      await updateStore(existingStoreId.value, payload)
      await auth.refreshStoreContext().catch(() => undefined)
      uni.showToast({ title: '门店资料已更新', icon: 'none' })
      setTimeout(() => {
        const pages = getCurrentPages()
        if (pages.length > 1) {
          uni.navigateBack({ delta: 1 })
        } else {
          uni.switchTab({ url: '/pages/index/index' })
        }
      }, 400)
    } else {
      const province = PROVINCES.find((p) => p.code === form.provinceCode)
      const city = cityOptions.value.find((c) => c.code === form.cityCode)
      const payload: StoreApplyRequest = {
        storeName: form.storeName.trim(),
        contactName: form.contactName.trim() || undefined,
        contactPhone: form.contactPhone.trim(),
        provinceCode: form.provinceCode,
        provinceName: province?.name,
        cityCode: form.cityCode,
        cityName: city?.name,
        districtName: form.districtName.trim() || undefined,
        address: form.address.trim(),
        lng: form.lng.trim(),
        lat: form.lat.trim(),
        coordinateSystem: COORDINATE_SYSTEM
      }
      if (form.storefrontUrl.trim()) {
        payload.storefrontUrl = form.storefrontUrl.trim()
      }
      if (form.licenseUrl.trim()) {
        payload.licenseUrl = form.licenseUrl.trim()
      }
      const created = await applyStore(payload)
      cart.reset()
      await auth.bootstrap().catch(() => undefined)
      await auth.switchStore(created.id).catch(() => undefined)
      uni.showToast({ title: '入驻申请已提交，等待平台审核', icon: 'none' })
      setTimeout(() => {
        uni.switchTab({ url: '/pages/index/index' })
      }, 500)
    }
  } catch {
    // 错误码 COMMON_400_001 / STORE_422_002 等由请求层统一提示
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <view class="page register-page">
    <view v-if="loading" class="register-loading">
      <view class="skeleton register-skeleton__banner" />
      <view class="skeleton register-skeleton__form" />
    </view>

    <template v-else>
      <view v-if="existingMode" class="card register-status">
        <view class="register-status__head">
          <text class="register-status__title">当前门店认证状态</text>
          <StatusBadge :status="existingAuthStatus" :label="authStatusText" />
        </view>
        <view class="muted">
          {{
            existingAuthStatus === STORE_AUTH_STATUS.APPROVED
              ? '门店已认证通过，可查看真实批发价并下单。'
              : existingAuthStatus === STORE_AUTH_STATUS.REJECTED
                ? `认证被驳回${existingAuthRemark ? `：${existingAuthRemark}` : ''}。可修改资料后联系平台重新审核。`
                : '门店认证审核中，审核通过后解锁真实批发价。'
          }}
        </view>
        <view class="register-status__meta">
          门店编号：<text class="num">{{ auth.currentStore?.storeNo || '—' }}</text>
          · 区域：{{ existingRegionText || '—' }}
          · 坐标：{{ existingCoordinateText }}
        </view>
      </view>

      <view v-if="existingMode && !canEdit" class="card register-readonly-note">
        当前账号为门店店员（STAFF），仅门店主账号（OWNER）可修改门店资料；以下内容为只读展示。
      </view>

      <view v-if="!existingMode" class="card register-intro">
        <view class="register-intro__title">申请门店入驻</view>
        <view class="muted">
          提交后门店状态为待审核（PENDING），审核通过后解锁真实批发价；坐标统一使用 gcj02 坐标系（未集成任何商业地图 SDK）。
        </view>
      </view>

      <view class="card register-card">
        <view class="register-section-title">基础信息</view>

        <view class="register-field">
          <text class="register-field__label">门店名称 <text class="register-field__required">*</text></text>
          <input v-model="form.storeName" class="register-field__input" maxlength="128" placeholder="如：宁波江北便利店" :disabled="!canEdit" />
        </view>
        <view class="register-field">
          <text class="register-field__label">联系人</text>
          <input v-model="form.contactName" class="register-field__input" maxlength="64" placeholder="门店联系人姓名" :disabled="!canEdit" />
        </view>
        <view class="register-field">
          <text class="register-field__label">联系电话 <text class="register-field__required">*</text></text>
          <input v-model="form.contactPhone" class="register-field__input" type="number" maxlength="20" placeholder="用于审核与配送联系" :disabled="!canEdit" />
        </view>

        <template v-if="!existingMode">
          <view class="register-field">
            <text class="register-field__label">所在省份 <text class="register-field__required">*</text></text>
            <picker mode="selector" :range="provinceNames" :value="provinceIndex" @change="onProvinceChange">
              <view class="register-field__picker">
                <text>{{ PROVINCES[provinceIndex]?.name || '请选择省份' }}</text>
                <text class="register-field__picker-arrow">▾</text>
              </view>
            </picker>
          </view>
          <view class="register-field">
            <text class="register-field__label">所在城市 <text class="register-field__required">*</text></text>
            <picker
              mode="selector"
              :range="cityNames"
              :value="cityIndex"
              :disabled="cityOptions.length === 0"
              @change="onCityChange"
            >
              <view class="register-field__picker" :class="{ 'is-disabled': cityOptions.length === 0 }">
                <text>{{ cityOptions[cityIndex]?.name || '请先选择省份' }}</text>
                <text class="register-field__picker-arrow">▾</text>
              </view>
            </picker>
          </view>
          <view class="register-field">
            <text class="register-field__label">区县（可选）</text>
            <input v-model="form.districtName" class="register-field__input" maxlength="32" placeholder="如：江北区" />
          </view>
        </template>

        <view class="register-field">
          <text class="register-field__label">详细地址 <text class="register-field__required">*</text></text>
          <input v-model="form.address" class="register-field__input" maxlength="255" placeholder="街道、门牌号" :disabled="!canEdit" />
        </view>

        <template v-if="!existingMode">
          <view class="register-section-title register-section-title--gap">门店坐标（gcj02）</view>
          <view class="register-coord-row">
            <view class="register-field register-field--half">
              <text class="register-field__label">经度 <text class="register-field__required">*</text></text>
              <input v-model="form.lng" class="register-field__input" type="digit" maxlength="12" placeholder="如 121.550000" />
            </view>
            <view class="register-field register-field--half">
              <text class="register-field__label">纬度 <text class="register-field__required">*</text></text>
              <input v-model="form.lat" class="register-field__input" type="digit" maxlength="12" placeholder="如 29.880000" />
            </view>
          </view>
          <view class="register-locate">
            <view class="btn-ghost register-locate__btn" @tap="locate">
              <text>{{ locating ? '定位中…' : '获取当前坐标（gcj02）' }}</text>
            </view>
            <text class="register-locate__hint">仅一次性获取原生定位，未集成高德/百度/腾讯地图 SDK；H5 预览请手动填写。</text>
          </view>
        </template>
      </view>

      <view class="card register-card">
        <view class="register-section-title">门店资质图片</view>
        <view class="register-upload-hint">
          门头照与营业执照将直接调用受控图片上传接口（scene=STORE_CERT，支持 JPEG/PNG/WEBP，单张不超过 5MB）；上传成功后自动回填对象 key，随门店资料提交。
        </view>

        <view class="register-image-row">
          <view class="register-image-box">
            <view class="register-image-box__label">门头照</view>
            <view class="register-image-box__preview" @tap="openStoreImage('storefront')">
              <image
                v-if="storefrontLocal"
                class="register-image-box__img"
                :src="storefrontLocal"
                mode="aspectFill"
              />
              <image
                v-else-if="isImageUrl(form.storefrontUrl)"
                class="register-image-box__img"
                :src="form.storefrontUrl"
                mode="aspectFill"
              />
              <view v-else class="register-image-box__placeholder">
                <text>{{ uploadingKind === 'storefront' ? '上传中…' : storefrontLocal || form.storefrontUrl ? '已上传（可点击重新上传）' : '点击拍照或选择门头照' }}</text>
              </view>
            </view>
            <input
              v-model="form.storefrontUrl"
              class="register-field__input register-image-box__input"
              maxlength="255"
              placeholder="门头照对象 key（上传后自动回填）"
              :disabled="!canEdit"
            />
          </view>

          <view class="register-image-box">
            <view class="register-image-box__label">营业执照</view>
            <view class="register-image-box__preview" @tap="openStoreImage('license')">
              <image
                v-if="licenseLocal"
                class="register-image-box__img"
                :src="licenseLocal"
                mode="aspectFill"
              />
              <image
                v-else-if="isImageUrl(form.licenseUrl)"
                class="register-image-box__img"
                :src="form.licenseUrl"
                mode="aspectFill"
              />
              <view v-else class="register-image-box__placeholder">
                <text>{{ uploadingKind === 'license' ? '上传中…' : licenseLocal || form.licenseUrl ? '已上传（可点击重新上传）' : '点击拍照或选择营业执照' }}</text>
              </view>
            </view>
            <input
              v-model="form.licenseUrl"
              class="register-field__input register-image-box__input"
              maxlength="255"
              placeholder="营业执照对象 key（上传后自动回填）"
              :disabled="!canEdit"
            />
          </view>
        </view>
      </view>

      <view v-if="canEdit" class="register-actions">
        <view
          class="btn-primary register-submit"
          :class="{ 'is-disabled': submitting }"
          @tap="handleSubmit"
        >
          <text>{{ submitting ? '提交中…' : existingMode ? '保存门店资料' : '提交入驻申请' }}</text>
        </view>
        <view v-if="existingMode && existingAuthStatus === STORE_AUTH_STATUS.REJECTED" class="register-reject-note">
          提示：当前后端未提供“重新提交认证审核”接口，保存资料不会自动重置审核状态；请联系平台重新审核。
        </view>
      </view>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.register-page {
  padding: 24rpx $page-pad 64rpx;
}

.register-loading {
  padding-top: 8rpx;
}

.register-skeleton__banner {
  height: 180rpx;
  margin-bottom: 20rpx;
}

.register-skeleton__form {
  height: 720rpx;
}

.register-status,
.register-intro {
  margin-bottom: 16rpx;
}

.register-status__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10rpx;
}

.register-status__title,
.register-intro__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 8rpx;
}

.register-status__meta {
  margin-top: 10rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}

.register-card {
  margin-bottom: 16rpx;
}

.register-section-title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 16rpx;
}

.register-section-title--gap {
  margin-top: 28rpx;
}

.register-field {
  margin-bottom: 20rpx;
}

.register-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.register-field__required {
  color: $danger-500;
}

.register-field__input {
  height: $hit-min;
  padding: 0 20rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
}

.register-field__picker {
  height: $hit-min;
  padding: 0 20rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: $fs-base;
  color: $text-1;
}

.register-field__picker.is-disabled {
  color: $text-disabled;
}

.register-field__picker-arrow {
  color: $text-4;
  font-size: 24rpx;
}

.register-coord-row {
  display: flex;
  gap: 16rpx;
}

.register-field--half {
  flex: 1;
  min-width: 0;
}

.register-locate {
  display: flex;
  align-items: center;
  gap: 12rpx;
  flex-wrap: wrap;
}

.register-locate__btn {
  padding: 0 24rpx;
  flex-shrink: 0;
}

.register-locate__hint {
  flex: 1;
  min-width: 240rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.5;
}

.register-upload-hint {
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $amber-50;
  color: $amber-700;
  font-size: $fs-aux;
  line-height: 1.6;
  margin-bottom: 20rpx;
}

.register-image-row {
  display: flex;
  gap: 16rpx;
}

.register-image-box {
  flex: 1;
  min-width: 0;
}

.register-image-box__label {
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.register-image-box__preview {
  width: 100%;
  height: 200rpx;
  border-radius: $r-md;
  border: 2rpx dashed $border-strong;
  background: $gray-50;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.register-image-box__img {
  width: 100%;
  height: 100%;
}

.register-image-box__placeholder {
  padding: 12rpx;
  text-align: center;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.5;
}

.register-image-box__input {
  margin-top: 10rpx;
  height: $hit-min;
  font-size: $fs-sm;
}

.register-readonly-note {
  margin-bottom: 16rpx;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  background: $amber-50;
  border: 2rpx solid $amber-200;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.register-actions {
  margin-top: 24rpx;
}

.register-submit {
  width: 100%;
}

.register-reject-note {
  margin-top: 16rpx;
  padding: 16rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-aux;
  line-height: 1.6;
}
</style>
