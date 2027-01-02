<script setup lang="ts">
import { onLaunch } from '@dcloudio/uni-app'

onLaunch(() => {
  // 启动阶段不初始化任何第三方 SDK（微信/支付宝/推送/统计）；所有业务请求在隐私政策同意后才允许发出
})
</script>

<style lang="scss">
page {
  --brand-600: #0a72e0;
  --brand-500: #2086f0;
  --brand-50: #f1f8ff;
  --amber-500: #f5a524;
  --promo-500: #ff7a1a;
  --success-500: #12a150;
  --danger-500: #e5484d;
  --text-1: #16202c;
  --text-3: #4a5665;
  --text-4: #6b7887;
  --border-subtle: #e6ecf2;
  --bg-page: #f4f7fa;
  --bg-surface: #ffffff;
  background: var(--bg-page);
  color: var(--text-1);
  font-family: -apple-system, BlinkMacSystemFont, 'HarmonyOS Sans SC', 'PingFang SC', 'Hiragino Sans GB',
    'Microsoft YaHei', sans-serif;
  font-size: 28rpx;
}

view,
text,
image,
button,
input,
textarea,
scroll-view,
swiper,
swiper-item {
  box-sizing: border-box;
}

button {
  margin: 0;
  padding: 0;
  background: transparent;
  color: inherit;
  font-size: inherit;
  font-weight: inherit;
  line-height: inherit;
  border-radius: 0;
}

button::after {
  border: none;
}

.page {
  min-height: 100vh;
  background: $bg-page;
  color: $text-1;
}

.page-content {
  padding: 24rpx $page-pad 0;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: $hit-min;
}

.section-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.section-more {
  display: flex;
  align-items: center;
  min-height: $hit-min;
  padding: 0 8rpx;
  font-size: $fs-sm;
  color: $brand-600;
}

.muted {
  color: $text-4;
  font-size: $fs-sm;
}

.strong {
  font-weight: $fw-semibold;
}

.ellipsis {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.ellipsis-2 {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 120rpx 32rpx;
  color: $text-4;
  font-size: $fs-base;
}

.empty-state__icon {
  width: 240rpx;
  height: 160rpx;
  margin-bottom: 24rpx;
  border-radius: $r-lg;
  background: $gray-100;
  display: flex;
  align-items: center;
  justify-content: center;
  color: $gray-400;
  font-size: $fs-sm;
}

.skeleton {
  background: $gray-100;
  border-radius: $r-sm;
  animation: skeleton-breathe 1.4s ease-in-out infinite;
}

@keyframes skeleton-breathe {
  0%,
  100% {
    opacity: 1;
  }

  50% {
    opacity: 0.55;
  }
}

.safe-bottom {
  padding-bottom: env(safe-area-inset-bottom, 0px);
}
</style>
