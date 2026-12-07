// k6 load test for the payday read endpoints
// run: k6 run load/k6-payday.js
//      BASE_URL=http://localhost:30080 RAMP=2m HOLD=2m k6 run load/k6-payday.js
// only hits GET endpoints, never /api/agent/ask (that one costs money)
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:30080';
const TENANTS = Number(__ENV.TENANTS || 25);
const MAX_VUS = Number(__ENV.VUS || 50);
const SEARCH_WORDS = ['an', 'er', 'ma', 'li', 'son', 'el', 'ro', 'ch'];

export const options = {
  setupTimeout: '2m',
  scenarios: {
    ramp: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: __ENV.RAMP || '2m', target: MAX_VUS },
        { duration: __ENV.HOLD || '2m', target: MAX_VUS },
        { duration: __ENV.DOWN || '30s', target: 0 },
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    // any failed request fails the run
    http_req_failed: ['rate==0'],
    http_req_duration: ['p(95)<500'],
    checks: ['rate==1'],
  },
};

function headers(tenant) {
  return { headers: { 'X-Tenant-Id': String(tenant) } };
}

// grabs up to 200 employee ids per tenant so the test never asks for another tenant's id
export function setup() {
  const ids = {};
  for (let t = 1; t <= TENANTS; t++) {
    const res = http.get(`${BASE_URL}/api/employees?q=&limit=200`, headers(t));
    if (res.status !== 200) {
      throw new Error(`setup: tenant ${t} returned ${res.status}`);
    }
    ids[t] = res.json().map((e) => e.id);
  }
  return { ids };
}

function pick(arr) {
  return arr[Math.floor(Math.random() * arr.length)];
}

export default function (data) {
  const tenant = 1 + Math.floor(Math.random() * TENANTS);
  const id = pick(data.ids[tenant]);
  const p = headers(tenant);

  // one weighted pick per iteration, reads by id are the common case
  const r = Math.random();
  let res;
  let name;
  if (r < 0.3) {
    name = 'get_as_of';
    res = http.get(`${BASE_URL}/api/employees/${id}?asOf=2026-06-01`, { ...p, tags: { name } });
  } else if (r < 0.5) {
    name = 'pto';
    res = http.get(`${BASE_URL}/api/employees/${id}/pto`, { ...p, tags: { name } });
  } else if (r < 0.65) {
    name = 'history';
    res = http.get(`${BASE_URL}/api/employees/${id}/history`, { ...p, tags: { name } });
  } else if (r < 0.8) {
    name = 'reports';
    res = http.get(`${BASE_URL}/api/employees/${id}/reports`, { ...p, tags: { name } });
  } else {
    name = 'search';
    res = http.get(`${BASE_URL}/api/employees?q=${pick(SEARCH_WORDS)}&limit=20`, { ...p, tags: { name } });
  }

  check(res, { 'status is 200': (x) => x.status === 200 });
  sleep(0.05 + Math.random() * 0.1);
}
