// The time zone every unit test runs in.
//
// Build machines usually run in UTC, and so does many a developer's container, while a browser runs in each
// visitor's own zone. Code that quietly assumes UTC, building "midnight today" with setHours and sending it as UTC
// midnight, say, passes every test run in UTC and fails for real visitors. So the suite runs in a zone that is
// not UTC, is not a whole number of hours away from it, and changes with daylight saving, which a suite written
// against UTC or the developer's own zone notices. Each machine then also reaches the same verdict, whatever its
// own zone. Only the test runner is moved: a server the browser sweep starts keeps the machine's zone, because the
// browser it serves is pinned to UTC and a different server zone would make its page disagree with its hydration.

// The zone the tests gate, and the shipped Vitest configuration, run every unit test in.
const TEST_TIME_ZONE: string = 'America/St_Johns'

/** The environment that moves a test run into the test zone. */
export const testTimeZoneEnvironment = (): Readonly<Record<string, string>> => ({ TZ: TEST_TIME_ZONE })
