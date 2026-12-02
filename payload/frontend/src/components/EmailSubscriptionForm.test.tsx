// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import '@testing-library/jest-dom/vitest';
import EmailSubscriptionForm from './EmailSubscriptionForm';

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

function fillForm() {
  fireEvent.change(screen.getByLabelText('Рейс для подписки'), { target: { value: ' su-100 ' } });
  fireEvent.change(screen.getByLabelText('Дата вылета'), { target: { value: '2027-01-20' } });
  fireEvent.change(screen.getByLabelText('Электронная почта'), { target: { value: '  user@example.com  ' } });
  fireEvent.click(screen.getByRole('button', { name: 'Подписаться' }));
}

it('отправляет нормализованный рейс, дату и адрес на реальный endpoint', async () => {
  const request = vi.spyOn(globalThis, 'fetch').mockResolvedValue({ ok: true, status: 202 } as Response);
  render(<EmailSubscriptionForm />);
  fillForm();
  expect(await screen.findByRole('status')).toHaveTextContent('Проверьте почту');
  expect(request).toHaveBeenCalledWith('/api/v1/subscriptions/email', expect.objectContaining({
    method: 'POST',
    body: JSON.stringify({ flightIata: 'SU-100', flightDate: '2027-01-20', email: 'user@example.com' }),
  }));
});

it('объясняет недоступность сервера, не показывает ложный успех', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue({ ok: false, status: 503 } as Response);
  render(<EmailSubscriptionForm />);
  fillForm();
  expect(await screen.findByRole('alert')).toHaveTextContent('временно недоступен');
  expect(screen.queryByRole('status')).not.toBeInTheDocument();
});
