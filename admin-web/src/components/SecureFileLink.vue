<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import {
  fetchSecureFileBlob,
  filenameOfKey,
  isDirectUrl,
  isPdfObjectKey,
  isPreviewableObjectKey
} from '@/utils/secureFile'

const props = withDefaults(
  defineProps<{
    source?: string | null
    title?: string
    label?: string
    type?: 'auto' | 'image' | 'pdf'
  }>(),
  {
    source: null,
    title: '文件预览',
    label: '查看',
    type: 'auto'
  }
)

type FileKind = 'empty' | 'direct' | 'image' | 'pdf' | 'unsupported'

const kind = computed<FileKind>(() => {
  const raw = (props.source ?? '').trim()
  if (!raw) {
    return 'empty'
  }
  if (/^https?:\/\//i.test(raw)) {
    return 'direct'
  }
  // data: URL 不新开标签页（避免 data:text/html 等非可信内容），按不支持预览处理；仅 http(s) 允许新窗口打开
  if (isDirectUrl(raw)) {
    return 'unsupported'
  }
  if (!isPreviewableObjectKey(raw)) {
    return 'unsupported'
  }
  if (props.type === 'pdf' || isPdfObjectKey(raw)) {
    return 'pdf'
  }
  return 'image'
})

const loading = ref(false)
const dialogVisible = ref(false)
const objectUrl = ref('')
const downloadName = ref('file')

function revoke(): void {
  if (objectUrl.value) {
    URL.revokeObjectURL(objectUrl.value)
    objectUrl.value = ''
  }
}

async function handleOpen(): Promise<void> {
  const raw = (props.source ?? '').trim()
  if (!raw || loading.value) {
    return
  }
  if (kind.value === 'direct') {
    window.open(raw, '_blank', 'noopener')
    return
  }
  if (kind.value !== 'image' && kind.value !== 'pdf') {
    return
  }
  loading.value = true
  try {
    const { blob, filename } = await fetchSecureFileBlob(raw)
    revoke()
    objectUrl.value = URL.createObjectURL(blob)
    downloadName.value = filename || filenameOfKey(raw)
    dialogVisible.value = true
  } catch {
    // 请求层已统一提示（含 401 / 400 / 404 / 403）
  } finally {
    loading.value = false
  }
}

function triggerDownload(): void {
  if (!objectUrl.value) {
    return
  }
  const anchor = document.createElement('a')
  anchor.href = objectUrl.value
  anchor.download = downloadName.value
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
}

function handleClosed(): void {
  revoke()
}

onBeforeUnmount(() => {
  revoke()
})
</script>

<template>
  <span class="secure-file-link">
    <span v-if="kind === 'empty'" class="muted">—</span>
    <span v-else-if="kind === 'unsupported'" class="muted secure-file-link__raw">{{ source }}</span>
    <el-button v-else link type="primary" :loading="loading" @click="handleOpen">{{ label }}</el-button>

    <el-dialog
      v-model="dialogVisible"
      :title="title"
      width="780px"
      top="6vh"
      destroy-on-close
      append-to-body
      @closed="handleClosed"
    >
      <div class="secure-file-dialog__body">
        <img v-if="kind === 'image' && objectUrl" :src="objectUrl" :alt="title" class="secure-file-dialog__img" />
        <iframe v-else-if="kind === 'pdf' && objectUrl" :src="objectUrl" :title="title" class="secure-file-dialog__pdf" />
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">关闭</el-button>
        <el-button type="primary" :disabled="!objectUrl" @click="triggerDownload">下载文件</el-button>
      </template>
    </el-dialog>
  </span>
</template>

<style scoped>
.secure-file-link {
  display: inline-flex;
  align-items: center;
  max-width: 100%;
}

.secure-file-link__raw {
  word-break: break-all;
}

.secure-file-dialog__body {
  min-height: 240px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.secure-file-dialog__img {
  max-width: 100%;
  max-height: 68vh;
  object-fit: contain;
  display: block;
}

.secure-file-dialog__pdf {
  width: 100%;
  height: 68vh;
  border: 1px solid var(--border-subtle);
  border-radius: var(--r-sm);
  background: var(--gray-50);
}
</style>
