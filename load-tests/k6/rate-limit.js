// Punto 6 de Pendientes 1: estrés sobre el rate limiting del Gateway (Redis real).
// Dispara ráfagas concurrentes contra un endpoint público para confirmar que
// GATEWAY_RATE_LIMIT_BURST_CAPACITY / GATEWAY_RATE_LIMIT_REPLENISH_RATE se cumplen
// contra el stack real (no contra dobles), y reporta p95/p99 de latencia.
//
// Uso:
//   docker run --rm --network host -v $(pwd):/scripts grafana/k6 run \
//     -e GATEWAY_URL=http://localhost:8080 /scripts/rate-limit.js

import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const GATEWAY_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';
const status429 = new Counter('status_429');
const status200 = new Counter('status_200');
const statusOther = new Counter('status_other');

export const options = {
  scenarios: {
    burst: {
      executor: 'per-vu-iterations',
      vus: 80,
      iterations: 1,
      maxDuration: '10s',
    },
    sustained: {
      executor: 'constant-arrival-rate',
      rate: 30, // por encima del replenishRate=20 configurado en .env
      timeUnit: '1s',
      duration: '20s',
      preAllocatedVUs: 50,
      startTime: '12s',
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<1000'],
  },
};

export default function () {
  const res = http.get(`${GATEWAY_URL}/api/v1/categories`);
  check(res, {
    'status es 200 o 429 (nunca 5xx)': (r) => r.status === 200 || r.status === 429,
  });
  if (res.status === 429) status429.add(1);
  else if (res.status === 200) status200.add(1);
  else statusOther.add(1);
}
