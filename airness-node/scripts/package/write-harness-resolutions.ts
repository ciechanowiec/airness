// The build's entry point that writes the harness's own resolutions, run after the compiler from the package's own
// directory. What it writes, and the refusal of an unreadable lockfile, are measured in harness-resolutions.ts.
import { writeResolutions } from '#package/harness-resolutions'

writeResolutions(process.cwd())
