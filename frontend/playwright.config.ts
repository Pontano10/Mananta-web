import { defineConfig, devices } from '@playwright/test';

const PUERTO = 4300;

export default defineConfig({
  testDir: 'e2e',
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: 0,
  reporter: process.env['CI'] ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: `http://127.0.0.1:${PUERTO}`,
    trace: 'off',
    // Permite usar un Chromium ya instalado (p. ej. en entornos sin descarga de navegadores).
    launchOptions: process.env['PW_CHROMIUM']
      ? { executablePath: process.env['PW_CHROMIUM'] }
      : undefined,
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: {
    // Prueba la build de producción (npm run build antes).
    command: `node e2e/servidor.mjs`,
    env: { PUERTO: String(PUERTO) },
    url: `http://127.0.0.1:${PUERTO}`,
    reuseExistingServer: !process.env['CI'],
  },
});
