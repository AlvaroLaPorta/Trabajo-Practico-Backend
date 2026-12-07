// Punto 6 de Pendientes 1: concurrencia real sobre el voto único (session_id, voter_sub, vote_type).
// Dispara el mismo voto en paralelo, a escala, contra una sesión de votación real ya abierta,
// para confirmar que la restricción unique de Postgres sostiene la concurrencia a mayor escala
// que los 2 hilos usados en PlatformPostgresIT.
//
// Requiere una sesión de votación real ya abierta (ver docs/evidencia-integral-2026-11-25.md,
// sección "Recorrido Postman / flujo completo") y un token Bearer de un votante suscripto.
//
// Uso:
//   docker run --rm --network host -v $(pwd):/scripts grafana/k6 run \
//     -e GATEWAY_URL=http://localhost:8080 \
//     -e SESSION_ID=<uuid> -e VOTER_TOKEN=<jwt> -e TARGET_SUB=<sub> \
//     /scripts/vote-concurrency.js

import http from 'k6/http';
import { Counter } from 'k6/metrics';

const GATEWAY_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';
const SESSION_ID = __ENV.SESSION_ID;
const VOTER_TOKEN = __ENV.VOTER_TOKEN;
const TARGET_SUB = __ENV.TARGET_SUB;

const status201 = new Counter('status_201_created');
const status409 = new Counter('status_409_conflict');
const statusOther = new Counter('status_other_unexpected');

export const options = {
  scenarios: {
    duplicate_vote_storm: {
      executor: 'per-vu-iterations',
      vus: 50,
      iterations: 1,
      maxDuration: '15s',
    },
  },
};

export default function () {
  if (!SESSION_ID || !VOTER_TOKEN || !TARGET_SUB) {
    throw new Error('Definí SESSION_ID, VOTER_TOKEN y TARGET_SUB como variables de entorno (-e).');
  }
  const res = http.post(
    `${GATEWAY_URL}/api/v1/votes`,
    JSON.stringify({ sessionId: SESSION_ID, voteType: 'DEBATTER', targetUserSub: TARGET_SUB }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${VOTER_TOKEN}`,
      },
    }
  );
  if (res.status === 201) status201.add(1);
  else if (res.status === 409) status409.add(1);
  else statusOther.add(1);
}

export function handleSummary(data) {
  const created = data.metrics.status_201_created ? data.metrics.status_201_created.values.count : 0;
  const conflict = data.metrics.status_409_conflict ? data.metrics.status_409_conflict.values.count : 0;
  const other = data.metrics.status_other_unexpected ? data.metrics.status_other_unexpected.values.count : 0;
  console.log(`\n== Resultado esperado: exactamente 1x201 y el resto 409 ==`);
  console.log(`201 Created: ${created} | 409 Conflict: ${conflict} | Otro (inesperado): ${other}`);
  return { stdout: '' };
}
