import type { Access, FieldAccess, RequestContext } from 'payload'

// Writes only the application's own server code makes: the account and the session a sign-in creates, the session a
// renewal updates, the events the sign-in endpoints record. An endpoint's Local API calls state
// `overrideAccess: false`, so those writes pass through access like any caller's. They are admitted by a marker the
// server alone puts on `req.context`, through the Local API's `context` option: a REST or GraphQL caller cannot set
// the request context, and the marker is an object compared by identity, so no value a caller could send equals it.
const SYSTEM_KEY: string = 'system:write'

const SYSTEM_MARKER: Readonly<Record<string, never>> = Object.freeze({})

/**
 * The context of a Local API call the application's own server code makes. A new object on every call, because
 * Payload hands the context to the operation's hooks, which may add keys of their own to it.
 * @returns the context that marks the call as the server's own.
 */
export const systemContext = (): RequestContext => ({ [SYSTEM_KEY]: SYSTEM_MARKER })

/**
 * Whether a request carries the marker {@link systemContext} puts on it.
 * @param context - the request's context, absent on a request built without one.
 * @returns true for a call the application's own server code made.
 */
export const isSystemRequest = (context: RequestContext | undefined): boolean => context?.[SYSTEM_KEY] === SYSTEM_MARKER

/** The application's own server code only, through a Local API call that carries {@link systemContext}. */
export const systemOnly: Access = ({ req }) => isSystemRequest(req.context)

/** Field-level: the application's own server code only. */
export const systemOnlyField: FieldAccess = ({ req }) => isSystemRequest(req.context)
