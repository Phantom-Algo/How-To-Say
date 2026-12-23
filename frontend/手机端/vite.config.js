import { readFileSync } from 'node:fs'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

const resolve = { dedupe: ['vue'] }
const fs = { allow: ['.', '../shared'] }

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

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const keyPath = env.MOBILE_HTTPS_KEY
  const certPath = env.MOBILE_HTTPS_CERT
  if (Boolean(keyPath) !== Boolean(certPath)) throw new Error('请同时设置 MOBILE_HTTPS_KEY 和 MOBILE_HTTPS_CERT')
  const https = keyPath && certPath ? { key: readFileSync(keyPath), cert: readFileSync(certPath) } : undefined
  return { plugins: [vue()], resolve, server: { fs, host: '0.0.0.0', proxy, https }, preview: { proxy, https } }
})
