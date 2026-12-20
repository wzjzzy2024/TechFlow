import { check } from 'k6'

export const base = (__ENV.BASE_URL || 'http://localhost:8080') + '/api/v1'
export const profile = {
  stages: [{ duration:'15s',target:50 }, { duration:'30s',target:200 }, { duration:'15s',target:0 }],
  summaryTrendStats: ['avg','p(95)','p(99)','max'],
  thresholds: { checks:['rate==1'], http_req_failed:['rate==0'] }
}

export function validate(response, predicate) {
  check(response, { 'HTTP and business contract': r => {
    try { return predicate(r.status, r.json()) }
    catch (error) { return false }
  } })
}
