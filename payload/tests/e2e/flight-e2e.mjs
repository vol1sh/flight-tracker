// Dependency-free HTTP E2E through frontend Nginx -> real Spring Boot -> WireMock/PostgreSQL.
// The main run.sh additionally checks persistent rows in PostgreSQL with psql.
import { writeFileSync } from 'node:fs';
import assert from 'node:assert/strict';

const base = (process.env.BASE_URL ?? 'http://frontend').replace(/\/$/, '');
const date = new Date().toISOString().slice(0, 10);
const results = [];
const escapeXml = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
  .replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&apos;');

async function get(path) {
  const res = await fetch(`${base}${path}`, { signal: AbortSignal.timeout(30000) });
  const raw = await res.text();
  let data;
  try { data = JSON.parse(raw); } catch { data = raw; }
  return { status: res.status, data };
}
async function retry(fn, attempts = 6) {
  let error;
  for (let i = 0; i < attempts; i++) {
    try { return await fn(); }
    catch (err) { error = err; await new Promise(r => setTimeout(r, 1500)); }
  }
  throw error;
}
async function test(name, callback) {
  const started = Date.now();
  try {
    await callback();
    console.log(`PASS ${name}`);
    results.push({ name, duration: Date.now() - started });
  } catch (err) {
    console.error(`FAIL ${name}:`, err);
    results.push({ name, duration: Date.now() - started, failure: err.stack ?? String(err) });
  }
}

await test('frontend is served from Nginx', async () => {
  await retry(async () => {
    const r = await fetch(base, { signal: AbortSignal.timeout(20000) });
    assert.equal(r.status, 200);
    assert.match(await r.text(), /<html/i);
  });
});
await test('US-1 delayed flight via Nginx and WireMock', async () => {
  await retry(async () => {
    const response = await get(`/api/v1/flights/ZZ1002?date=${date}`);
    assert.equal(response.status, 200, JSON.stringify(response.data));
    assert.equal(response.data.flightIata, 'ZZ1002');
    assert.equal(response.data.flightDate, date);
    assert.equal(response.data.status, 'DELAYED');
    assert.equal(response.data.isDegraded, false);
  });
});
await test('US-1 persisted flight history is available', async () => {
  const response = await get(`/api/v1/flights/ZZ1002/history?date=${date}`);
  assert.equal(response.status, 200, JSON.stringify(response.data));
  assert.ok(Array.isArray(response.data));
  assert.ok(response.data.length > 0, 'history must contain the first observation');
});
await test('US-1 unknown flight returns 404 not a fake success', async () => {
  const response = await get(`/api/v1/flights/ZZ1999?date=${date}`);
  assert.equal(response.status, 404, JSON.stringify(response.data));
});

const failures = results.filter(r => r.failure);
const body = results.map(r => `  <testcase name="${escapeXml(r.name)}" time="${(r.duration/1000).toFixed(3)}">`
  + (r.failure ? `<failure message="assertion failed">${escapeXml(r.failure)}</failure>` : '')
  + '</testcase>').join('\n');
const xml = `<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="flight-tracker-HTTP-E2E" tests="${results.length}" failures="${failures.length}">\n${body}\n</testsuite>\n`;
writeFileSync('/reports/e2e-junit.xml', xml, 'utf8');
console.log(`E2E: ${results.length - failures.length}/${results.length} passed`);
process.exitCode = failures.length ? 1 : 0;
