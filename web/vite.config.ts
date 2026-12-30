import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 产物直接放进后端的静态目录，打包成一个 jar
export default defineConfig({
  plugins: [vue()],
  base: '/ui/',
  build: { outDir: '../src/main/resources/static/ui', emptyOutDir: true },
  server: { proxy: { '/api': 'http://127.0.0.1:6060' } },
})
