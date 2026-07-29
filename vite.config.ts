import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '0.0.0.0',
    port: 5173,
    allowedHosts: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',  // Java 后端端口
        changeOrigin: true,
        // SSE 流式传输必须配置：禁用代理缓冲，直接透传数据
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            // 请求不压缩，确保 SSE 流不被中断
            proxyReq.setHeader('Accept-Encoding', 'identity');
          });
          proxy.on('proxyRes', (proxyRes, _req, res) => {
            const ct = proxyRes.headers['content-type'] || '';
            if (ct.includes('text/event-stream')) {
              // 禁用所有缓冲：Vite/Nginx 级别的缓冲
              res.setHeader('X-Accel-Buffering', 'no');
              res.setHeader('Cache-Control', 'no-cache, no-transform');
              res.setHeader('Connection', 'keep-alive');
              // 立即刷新响应头，确保客户端能收到数据
              res.flushHeaders?.();
            }
          });
        }
      }
    }
  },
  css: {
    preprocessorOptions: {
      less: {
        javascriptEnabled: true
      }
    }
  }
});
