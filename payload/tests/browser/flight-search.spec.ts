import { expect, test } from '@playwright/test';

test('US-1: search a real flight from React through backend and WireMock', async ({ page }) => {
  const today = new Date().toISOString().slice(0, 10);
  await page.goto('/');
  await page.getByLabel(/номер рейса/i).first().fill('ZZ1002');
  await page.getByLabel(/дата рейса/i).first().fill(today);
  await page.getByRole('button', { name: /найти рейс/i }).first().click();
  await expect(page.getByText('ZZ1002', { exact: true }).first()).toBeVisible({ timeout: 25_000 });
  await expect(page.getByText(/задержан/i).first()).toBeVisible();
});
