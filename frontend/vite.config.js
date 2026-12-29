import { execFileSync } from 'node:child_process'
import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

function detectGitBranch() {
  try {
    return execFileSync('git', ['rev-parse', '--abbrev-ref', 'HEAD'], {
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore']
    }).trim()
  } catch {
    return ''
  }
}

function resolveNotFoundGameFile() {
  const override = process.env.VITE_404_GAME?.trim().toLowerCase()
  if (override === 'zhang') return 'ZhangRunGame.vue'
  if (override === 'dino') return 'DinoGame.vue'
  return detectGitBranch() === 'dev' ? 'ZhangRunGame.vue' : 'DinoGame.vue'
}

const notFoundGameFile = resolveNotFoundGameFile()

export default defineConfig(({ mode }) => ({
  // GitHub Pages 项目站点部署在 /final-assignment-for-springboot/ 子路径下
  base: mode === 'production' ? '/final-assignment-for-springboot/' : '/',
  resolve: {
    alias: {
      '@not-found-game': fileURLToPath(
        new URL(`./src/components/game/${notFoundGameFile}`, import.meta.url)
      )
    }
  },
  plugins: [
    vue({
      template: {
        compilerOptions: {
          isCustomElement: (tag) => tag === 'search'
        }
      }
    })
  ],
  build: {
    chunkSizeWarningLimit: 1000,
    rolldownOptions: {
      output: {
        codeSplitting: {
          groups: [
            {
              name: 'element-plus-icons',
              test: /node_modules[\\/]@element-plus[\\/]icons-vue/
            },
            {
              name: 'element-plus',
              test: /node_modules[\\/]element-plus/
            },
            {
              name: 'three-vendor',
              test: /node_modules[\\/]three/
            },
            {
              name: 'echarts-vendor',
              test: /node_modules[\\/](echarts|zrender)/
            },
            {
              name: 'gsap-vendor',
              test: /node_modules[\\/]gsap/
            },
            {
              name: 'vue-vendor',
              test: /node_modules[\\/](vue|vue-router|@vue|axios)/
            }
          ]
        }
      }
    }
  },
  server: {
    proxy: {
      '/api': {
        target: 'http://localhost:8080/api',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, '')
      },
      '/images': {
        target: 'http://localhost:8080',
        changeOrigin: true
      },
      '/uploads': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
}))
