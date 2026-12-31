// What a command answered, for the specs that stand in for docker.
import type { RunResult } from '@/exec.js'

export const answered = (stdout: string, code: number = 0): RunResult => ({ code, output: stdout, stdout })
