// One request of the image gate to the application it booted: through the loopback port the container is published on,
// and naming the application's own address, which is another one, since no port of the host belongs to the image.
import { request as httpRequest, type IncomingHttpHeaders, type IncomingMessage, type RequestOptions } from 'node:http'
import { request as httpsRequest } from 'node:https'
import { text } from 'node:stream/consumers'
import { LOOPBACK } from '#src/browser/browser-origin'

/** A request that is no plain GET. */
export interface SentRequest {
  readonly method: string
  readonly headers: Readonly<Record<string, string>>
  readonly body: string
}

/** How long one request may take: an application that started answers well within it. */
const PROBE_TIMEOUT_MS: number = 10_000

const MILLISECONDS_PER_SECOND: number = 1000

// What a failed request says: the system's error code when the connection failed, such as ECONNREFUSED while the
// server is not listening yet, and otherwise the error itself.
const problemOf = (error: unknown): string => String(error instanceof Error && 'code' in error ? error.code : error)

// The headers of an answer, named in lower case, with every Set-Cookie line kept, joined by line feeds as Playwright
// joins them, and several lines of any other header joined by commas.
const headerRecord = (headers: IncomingHttpHeaders): Readonly<Record<string, string>> =>
  Object.fromEntries(
    Object.entries(headers).flatMap(([name, value]): readonly (readonly [string, string])[] =>
      value === undefined ? [] : [[name, typeof value === 'string' ? value : value.join('\n')]],
    ),
  )

/** A whole answer to one request, with its headers named in lower case, or why none came. */
export type Answer =
  | {
      readonly status: number
      readonly headers: Readonly<Record<string, string>>
      readonly location: string | undefined
      readonly body: string
    }
  | { readonly problem: string }

/**
 * Ask the application one of its own addresses through the port it is published on, without following a redirect: a
 * redirect is the application answering. The request names the address's host, as a visitor's does, which `fetch`
 * would replace with the one it connects to.
 * @param url the address.
 * @param port the loopback port the application is published on.
 * @param request the method, the headers and the body of a request that has one.
 * @param timeoutMs how long the answer may take, shorter only in tests.
 * @returns the answer, or why none came in that time.
 */
export const askOnce = async (
  url: string,
  port: number,
  request?: SentRequest,
  timeoutMs: number = PROBE_TIMEOUT_MS,
): Promise<Answer> => {
  const { protocol, host, pathname, search }: URL = new URL(url)
  const signal: AbortSignal = AbortSignal.timeout(timeoutMs)
  const options: RequestOptions = {
    host: LOOPBACK,
    port,
    path: `${pathname}${search}`,
    method: request?.method ?? 'GET',
    headers: { ...request?.headers, host },
    agent: false,
    signal,
  }
  try {
    const response: IncomingMessage = await new Promise<IncomingMessage>((resolve, reject): void => {
      const start: typeof httpRequest = protocol === 'https:' ? httpsRequest : httpRequest
      start(options, resolve).on('error', reject).end(request?.body)
    })
    return {
      status: response.statusCode ?? 0,
      headers: headerRecord(response.headers),
      location: response.headers.location,
      body: await text(response),
    }
  } catch (error: unknown) {
    const seconds: string = String(timeoutMs / MILLISECONDS_PER_SECOND)
    return { problem: signal.aborted ? `nothing within ${seconds} seconds` : problemOf(error) }
  }
}
