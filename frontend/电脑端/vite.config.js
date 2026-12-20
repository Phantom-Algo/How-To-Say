import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const proxy = {
  '/api/v1': {
    target: 'http://127.0.0.1:8080',
    changeOrigin: true,
    configure(proxyServer) {
      proxyServer.on('proxyReq', (outgoing, incoming) => {
        outgoing.setHeader('X-HTS-Source', incoming.socket.remoteAddress ?? '127.0.0.1')
      })
    },
  },
}

export default defineConfig({ plugins: [vue()], server: { proxy }, preview: { proxy } })
