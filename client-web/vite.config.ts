import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  base: '/app/',
  plugins: [react()],
  test: {
    environment: 'jsdom',
    // Testing Library removes the rendered page after each test only when it finds a global afterEach
    globals: true,
    restoreMocks: true,
    unstubGlobals: true,
  },
})
