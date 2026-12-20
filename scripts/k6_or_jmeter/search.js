import http from 'k6/http'
import { sleep } from 'k6'
import { base, profile, validate } from './common.js'

export const options = profile
export default function () {
  const response = http.get(base+'/search/articles?q=Redis')
  validate(response, (status, body) => status === 200 && body.code === 0 &&
    body.data.engine === 'elasticsearch' && body.data.items.length > 0)
  sleep(0.05)
}
