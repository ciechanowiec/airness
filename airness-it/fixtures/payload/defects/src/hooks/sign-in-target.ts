import type { PayloadRequest } from 'payload'

export const signInTarget = (req: PayloadRequest): unknown => req.data?.['email']
