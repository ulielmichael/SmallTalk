import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// The server serves the result at /app. In development, "npm run dev" sends API calls to a local server.
export default defineConfig({
  base: '/app/',
  plugins: [react()],
  build: { outDir: '../target/classes/static/app', emptyOutDir: true },
  server: { proxy: { '/api': { target: 'http://localhost:8080', ws: true, changeOrigin: false } } },
})
