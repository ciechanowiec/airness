// The C library an image runs on follows from the base its final stage is built on.
import { describe, expect, it } from 'vitest'
import { cLibraryOf } from '@/run/dockerfiles.js'

describe('the C library an image runs on', () => {
  it.each([
    { base: 'FROM node:26.15.1-alpine', library: 'musl' },
    { base: 'FROM docker.io/library/alpine:3.24', library: 'musl' },
    { base: 'FROM --platform=linux/amd64 node:26-alpine AS runtime', library: 'musl' },
    { base: 'FROM gcr.io/distroless/nodejs26-debian13:nonroot', library: 'glibc' },
    { base: 'from node:26.15.1-trixie-slim', library: 'glibc' },
  ])('is $library for $base', ({ base, library }: { readonly base: string; readonly library: string }) => {
    expect(cLibraryOf(`# A comment names alpine.\n${base}\nCMD ["node"]\n`)).toBe(library)
  })

  it('follows the final stage, through an earlier one it starts from', () => {
    expect(cLibraryOf('FROM node:26-alpine AS build\nFROM gcr.io/distroless/nodejs26-debian13\n')).toBe('glibc')
    expect(cLibraryOf('FROM node:26-alpine AS Base\nFROM debian:13 AS other\nFROM base\n')).toBe('musl')
  })
})
