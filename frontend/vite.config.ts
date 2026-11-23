/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 운영에서는 Nginx 가 프론트와 API 를 같은 오리진에서 서빙하므로
// API Base URL 을 번들에 박지 않는다. 상대경로 /api/v1 만 사용한다.
// 로컬 개발에서만 dev server 가 /api 를 Edge 로 프록시한다.
export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: process.env.VITE_DEV_API_PROXY_TARGET ?? 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/app/test-setup.ts'],
    css: false,
    // CI 는 공유 러너에서 4 threads 로 26개 파일을 동시에 돌린다. 같은 파일이
    // 로컬에서 1.6초인데 CI 에서 11초가 걸리고, 기본값 5000ms 에 걸려 통과하는
    // 테스트가 실패했다 — 실제로 5021ms 에서 끊긴 적이 있다 (S15P21A308-419).
    //
    // 타임아웃은 상한이지 대기 시간이 아니다. 올려도 통과 경로는 느려지지 않는다.
    // 15초는 여전히 유한하므로 진짜 무한 대기는 그대로 잡힌다.
    testTimeout: 15_000,
    hookTimeout: 15_000,
  },
})
