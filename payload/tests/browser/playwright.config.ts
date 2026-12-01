import { defineConfig } from '@playwright/test';
export default defineConfig({
  testDir: '.',
  testMatch: '**/*.spec.ts',
  retries: 1,
  timeout: 45_000,
  use: {
    baseURL: process.env.BASE_URL || 'http://frontend',
    headless: true,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  reporter: [
    ['line'],
    ['junit', { outputFile: '/reports/browser-junit.xml' }],
    ['html', { outputFolder: '/reports/browser-html', open: 'never' }],
  ],
});
