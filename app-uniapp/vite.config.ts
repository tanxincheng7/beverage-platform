import { defineConfig, type PluginOption } from 'vite'
import uniModule from '@dcloudio/vite-plugin-uni'

// @dcloudio/vite-plugin-uni 以 CJS 发布，在 ESM（package.json type=module）下默认导入可能被包一层 default
const uni = (
  typeof uniModule === 'function' ? uniModule : (uniModule as unknown as { default: typeof uniModule }).default
) as () => PluginOption

export default defineConfig({
  plugins: [uni()],
  server: {
    host: '127.0.0.1',
    port: 5174,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      }
    }
  }
})
