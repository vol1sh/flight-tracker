import http from 'k6/http';
import { check } from 'k6';

const rate = Number(__ENV.RATE || '50');
const duration = __ENV.DURATION || '2m';
const base = __ENV.BASE_URL || 'http://frontend';
const date = new Date().toISOString().slice(0, 10);
const url = `${base}/api/v1/flights/ZZ1001?date=${date}`;

export const options = {
  scenarios: {
    cached_status: {
      executor: 'constant-arrival-rate',
      rate, timeUnit: '1s', duration,
      preAllocatedVUs: 80, maxVUs: 350,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<300'],
    checks: ['rate>0.99'],
    dropped_iterations: ['count==0'],
  },
};

export function setup() {
  const response = http.get(url);
  if (response.status !== 200) throw new Error(`Cannot warm cache: HTTP ${response.status}`);
}
export default function () {
  const r = http.get(url);
  check(r, {
    'HTTP 200': x => x.status === 200,
    'correct flight': x => {
      try { return x.json('flightIata') === 'ZZ1001'; }
      catch { return false; }
    },
  });
}
