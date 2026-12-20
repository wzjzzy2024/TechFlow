import http from 'k6/http'
import { sleep } from 'k6'
import { base, profile, validate } from './common.js'

export const options = profile
export default function () {
  const response = http.get(base+'/articles/1')
  validate(response, (status, body) => status === 200 && body.code === 0 && body.data.id === 1)
  sleep(0.05)
}
