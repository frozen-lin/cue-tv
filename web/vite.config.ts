import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [vue(), tailwindcss()],
  build: {
    // 直接输出到 server 模块的资源目录，Gradle 打包 APK 时随 classpath 一起进入安装包。
    outDir: '../server/src/main/resources/web',
    emptyOutDir: true,
  },
})
