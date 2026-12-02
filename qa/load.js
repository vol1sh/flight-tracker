import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
const rate = Number(__ENV.LOAD_RATE || 5);
const duration = __ENV.LOAD_DURATION || '60s';
const base = 'http://frontend/api/v1/flights';
const date = '2026-10-25';
export const options = {
  scenarios: { read_workload: { executor: 'constant-arrival-rate', rate, timeUnit: '1s',
    duration, preAllocatedVUs: Math.max(10, Math.ceil(rate / 2)), maxVUs: Math.max(30, rate * 2) } },
  thresholds: {
    http_req_failed: ['rate<0.01'], checks: ['rate>0.99'], dropped_iterations: ['count==0'],
    'http_req_duration{operation:status}': ['p(95)<300'],
    'http_req_duration{operation:history}': ['p(95)<500'],
  },
};
export default function () {
  const n = exec.scenario.iterationInTest;
  const code = n % 2 === 0 ? 'QX9102' : 'QX9103';
  const history = n % 10 >= 7;
  const operation = history ? 'history' : 'status';
  const res = http.get(`${base}/${code}${history ? '/history' : ''}?date=${date}`, {
    tags: { operation, name: operation }, timeout: '10s',
  });
  check(res, {
    'HTTP 200': r => r.status === 200,
    'correct payload': r => {
      try {
        const body = r.json();
        const expected = code === 'QX9102' ? 'LANDED' : 'DELAYED';
        return history ? Array.isArray(body) && body.length > 0 && body[0].newStatus === expected
          : body.flightIata === code && body.flightDate === date && body.status === expected && body.isDegraded === false;
      } catch (_) { return false; }
    },
  });
}
export function handleSummary(data) {
  const metrics = data.metrics;
  const lines = [`Target: ${rate} requests/s, duration: ${duration}`];
  for (const [name, metric] of Object.entries(metrics)) {
    if (['http_reqs','http_req_failed','http_req_duration','checks','dropped_iterations','iterations'].includes(name)
        || name.startsWith('http_req_duration{')) {
      lines.push(`${name}: ${JSON.stringify(metric.values)} ${JSON.stringify(metric.thresholds || {})}`);
    }
  }
  return { stdout: lines.join('\n') + '\n', [`/reports/k6-${rate}.json`]: JSON.stringify(data, null, 2) };
}
