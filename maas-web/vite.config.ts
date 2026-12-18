import { fileURLToPath, URL } from 'node:url'
import { readFileSync } from 'node:fs'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

// 构建期读取版本号注入前端（见 src/env.d.ts 的 __APP_VERSION__）
const pkg = JSON.parse(
  readFileSync(fileURLToPath(new URL('./package.json', import.meta.url)), 'utf8')
) as { version?: string }

// Vite 配置：/api 与 /ws 代理到 maas-gateway（默认 http://localhost:18080；容器内为 http://maas-gateway:8080）
// 网关宿主端口为 18080（compose 映射 18080:8080），可用 VITE_GATEWAY_URL 覆盖。
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const gateway = env.VITE_GATEWAY_URL || 'http://localhost:18080'
  return {
    plugins: [vue()],
    define: { __APP_VERSION__: JSON.stringify(pkg.version ?? '') },
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) }
    },
    server: {
      port: 5173,
      // LAN/VPN 域名访问必须显式放行，否则 Vite 返回 403 且页面无响应
      allowedHosts: (process.env.VITE_ALLOWED_HOSTS || env.VITE_ALLOWED_HOSTS
        || '.maas.internal,localhost,127.0.0.1')
        .split(',').map((host) => host.trim()).filter(Boolean),
      // 容器/虚拟机 bind mount 场景下 inotify 可能不触发，用 VITE_USE_POLLING=true 开启轮询监听
      watch: { usePolling: env.VITE_USE_POLLING === 'true' },
      proxy: {
        // 保留浏览器 Host，供后端按当前访问地址生成预签名/公共地址
        '/api': { target: gateway, changeOrigin: false, xfwd: true },
        '/ws': { target: gateway, ws: true, changeOrigin: false, xfwd: true },
        '/actuator': { target: gateway, changeOrigin: false, xfwd: true }
      }
    }
  }
})
