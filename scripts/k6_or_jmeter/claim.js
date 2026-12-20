import http from 'k6/http'
import { sleep } from 'k6'
import { Counter } from 'k6/metrics'
import { SharedArray } from 'k6/data'
import { base, profile, validate } from './common.js'

const tokens = new SharedArray('accounts', () => JSON.parse(open(__ENV.ACCOUNTS)))
const accepted = new Counter('accepted')
const duplicate = new Counter('duplicate')
const soldOut = new Counter('sold_out')
export const options = { ...profile, thresholds:{ ...profile.thresholds, accepted:['count==20'] } }
const expected = http.expectedStatuses(200,409)
export default function () {
  const response = http.post(base+'/campaigns/'+__ENV.CAMPAIGN+'/claim',null,{
    headers: { Authorization:'Bearer '+tokens[__VU-1] }, responseCallback:expected
  })
  validate(response, (status, body) => {
    if (status === 200 && body.code === 0 && body.data.claimStatus === 'PROCESSING') accepted.add(1)
    else if (status === 409 && body.code === 40902) duplicate.add(1)
    else if (status === 409 && body.code === 40903) soldOut.add(1)
    else return false
    return true
  })
  sleep(1)
}
