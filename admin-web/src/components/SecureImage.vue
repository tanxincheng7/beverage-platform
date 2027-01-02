<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  fetchSecureFileBlob,
  isDirectUrl,
  isPdfObjectKey,
  isPreviewableObjectKey
} from '@/utils/secureFile'

const props = withDefaults(
  defineProps<{
    src?: string | null
    alt?: string
    fit?: 'fill' | 'contain' | 'cover' | 'none' | 'scale-down'
    preview?: boolean
    emptyText?: string
    errorText?: string
  }>(),
  {
    src: null,
    alt: '业务图片',
    fit: 'cover',
    preview: true,
    emptyText: '暂无图片',
    errorText: '图片加载失败'
  }
)

type ImageMode = 'empty' | 'direct' | 'secure' | 'unsupported'

const mode = computed<ImageMode>(() => {
  const raw = (props.src ?? '').trim()
  if (!raw) {
    return 'empty'
  }
  if (isDirectUrl(raw)) {
    return 'direct'
  }
  if (isPreviewableObjectKey(raw)) {
    return isPdfObjectKey(raw) ? 'unsupported' : 'secure'
  }
  return 'unsupported'
})

const loading = ref(false)
const failed = ref(false)
const objectUrl = ref('')
let loadSeq = 0

const displaySrc = computed(() => {
  if (mode.value === 'direct') {
    const raw = (props.src ?? '').trim()
    // 对象 key 类 PDF 不走图片展示
    return /\.pdf$/i.test(raw) ? '' : raw
  }
  if (mode.value === 'secure') {
    return objectUrl.value
  }
  return ''
})

function revokeObjectUrl(): void {
  if (objectUrl.value) {
    URL.revokeObjectURL(objectUrl.value)
    objectUrl.value = ''
  }
}

watch(
  () => props.src,
  (value) => {
    const seq = ++loadSeq
    revokeObjectUrl()
    failed.value = false
    loading.value = false
    const raw = (value ?? '').trim()
    if (!raw || mode.value !== 'secure') {
      return
    }
    loading.value = true
    fetchSecureFileBlob(raw)
      .then(({ blob }) => {
        if (seq !== loadSeq) {
          return
        }
        objectUrl.value = URL.createObjectURL(blob)
      })
      .catch(() => {
        if (seq !== loadSeq) {
          return
        }
        failed.value = true
      })
      .finally(() => {
        if (seq === loadSeq) {
          loading.value = false
        }
      })
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  loadSeq += 1
  revokeObjectUrl()
})
</script>

<template>
  <div class="secure-image">
    <div v-if="mode === 'empty'" class="secure-image__placeholder">{{ emptyText }}</div>
    <div v-else-if="mode === 'unsupported'" class="secure-image__placeholder secure-image__placeholder--wrap">
      暂不支持安全预览：<span class="secure-image__key">{{ src }}</span>
    </div>
    <div v-else-if="mode === 'secure' && loading" class="secure-image__placeholder">加载中…</div>
    <div v-else-if="mode === 'secure' && failed" class="secure-image__placeholder">{{ errorText }}</div>
    <div v-else-if="mode === 'direct' && !displaySrc" class="secure-image__placeholder">{{ errorText }}</div>
    <el-image
      v-else
      :src="displaySrc"
      :preview-src-list="preview && displaySrc ? [displaySrc] : []"
      :alt="alt"
      :fit="fit"
      preview-teleported
      hide-on-click-modal
      class="secure-image__el"
    >
      <template #error>
        <div class="secure-image__placeholder">{{ errorText }}</div>
      </template>
    </el-image>
  </div>
</template>

<style scoped>
.secure-image {
  width: 100%;
  height: 100%;
  min-width: 0;
  overflow: hidden;
}

.secure-image__el {
  display: block;
  width: 100%;
  height: 100%;
}

.secure-image__placeholder {
  width: 100%;
  height: 100%;
  min-height: 44px;
  padding: 4px 6px;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
  font-size: var(--fs-12);
  color: var(--text-4);
  background: var(--gray-50);
  word-break: break-all;
}

.secure-image__placeholder--wrap {
  flex-direction: column;
  gap: 2px;
}

.secure-image__key {
  font-family: var(--font-num);
  font-size: var(--fs-12);
  color: var(--text-3);
}
</style>
