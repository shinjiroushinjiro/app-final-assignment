import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    // 自分の PC の中だけで待ち受ける（--host は付けない）
    host: '127.0.0.1',
    port: 5173,
    strictPort: true, // 番号が使われていたら、別の番号に逃げず、止まる
    // 画面から /api を呼ぶと、裏側（8080）へ渡す
    proxy: { '/api': 'http://127.0.0.1:8080' },
  },
  test: { environment: 'jsdom' },
})
