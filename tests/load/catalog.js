// k6: vitrine com o que estiver no ar. Rode por ./dev.ps1 cache, que compara com e sem Redis.
import http from 'k6/http';

const SECONDS = Number(__ENV.SECONDS);
export const options = { vus: 50, duration: `${SECONDS}s`, summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'] };
const ids = JSON.parse(__ENV.IDS);

export default function () {
  const path = __ITER % 5 === 0 ? '' : `/${ids[Math.floor(Math.random() * ids.length)]}`;
  http.get(`http://catalog:8080/api/v1/products${path}`);
}

export function handleSummary({ metrics }) {
  const trend = Object.fromEntries(Object.entries(metrics.http_req_duration.values).map(([k, v]) => [k, Number(v.toFixed(1))]));
  return { stdout: JSON.stringify({ perSecond: Math.round(metrics.http_reqs.values.count / SECONDS), ms: trend,
    failed: metrics.http_req_failed.values.passes }) };
}
