import { writeFileSync } from 'node:fs'
import { connect } from 'node:net'

const socket = connect(Number(process.env.IT_DATABASE_PORT), '127.0.0.1')
socket.once('error', () => process.exit(1))
socket.once('connect', () => {
  socket.destroy()
  if (process.argv[2] === undefined) {
    process.exit(0)
  }
  writeFileSync(process.argv[2], 'holding\n')
  setTimeout(() => process.exit(0), 600_000)
})
