import { generateKeyPairSync, randomUUID, sign } from 'node:crypto'
import { createServer } from 'node:http'

const issuer = `http://127.0.0.1:${process.argv[2]}`
const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
const key = { ...publicKey.export({ format: 'jwk' }), kid: 'fixture', alg: 'RS256', use: 'sig' }
const nonces = new Map()
const encoded = (value) => Buffer.from(JSON.stringify(value)).toString('base64url')
const signed = (claims) => {
  const content = `${encoded({ alg: 'RS256', kid: 'fixture', typ: 'JWT' })}.${encoded(claims)}`
  return `${content}.${sign('sha256', Buffer.from(content), privateKey).toString('base64url')}`
}
const json = (response, body) => {
  response.writeHead(200, { 'content-type': 'application/json' })
  response.end(JSON.stringify(body))
}
createServer((request, response) => {
  const url = new URL(request.url, issuer)
  if (url.pathname === '/authorize') {
    const code = randomUUID()
    nonces.set(code, url.searchParams.get('nonce'))
    const back = new URL(url.searchParams.get('redirect_uri'))
    back.searchParams.set('code', code)
    back.searchParams.set('state', url.searchParams.get('state'))
    response.writeHead(302, { location: back.href })
    response.end()
  } else if (url.pathname === '/token') {
    let body = ''
    request.on('data', (chunk) => {
      body += chunk
    })
    request.on('end', () => {
      const form = new URLSearchParams(body)
      const now = Math.floor(Date.now() / 1000)
      const claims = { iss: issuer, sub: 'visitor', aud: form.get('client_id'), iat: now, exp: now + 300 }
      const nonce = nonces.get(form.get('code'))
      json(response, {
        access_token: randomUUID(),
        token_type: 'Bearer',
        expires_in: 300,
        scope: 'openid',
        id_token: signed(nonce ? { ...claims, nonce } : claims),
      })
    })
  } else if (url.pathname === '/jwks') {
    json(response, { keys: [key] })
  } else {
    response.writeHead(404)
    response.end()
  }
}).listen(Number(process.argv[2]), '127.0.0.1')
