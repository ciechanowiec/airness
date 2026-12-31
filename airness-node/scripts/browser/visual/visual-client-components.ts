// The client components of the visual fixture that the pages render beside their markup: one that logs a page
// error, one that glides into place, a guard, a menu, and one that echoes an axe run back into the page.

export const COMPLAINT: string = `'use client'
import { useEffect } from 'react'

export function Complaint(): React.JSX.Element {
  useEffect((): void => {
    console.error('fixture page error')
  }, [])
  return <p>This page logs an error.</p>
}
`

export const GLIDE: string = [
  "'use client'",
  "import { useEffect, useRef } from 'react'",
  '',
  'export function Glide(): React.JSX.Element {',
  '  const panel = useRef<HTMLDivElement>(null)',
  '  useEffect((): void => {',
  '    const animation: Animation | undefined = panel.current?.animate(',
  "      [{ transform: 'translateY(8px)' }, { transform: 'none' }],",
  "      { duration: 200, fill: 'backwards' },",
  '    )',
  '    if (animation !== undefined) {',
  '      animation.startTime = performance.now()',
  '    }',
  '  }, [])',
  '  return <div ref={panel}><p>Glides into place.</p></div>',
  '}',
  '',
].join('\n')

export const GUARD: string = [
  "'use client'",
  "import { useRef } from 'react'",
  '',
  'export function Guard({ redirects }: { redirects: boolean }): React.JSX.Element {',
  '  const target = useRef<HTMLButtonElement>(null)',
  '  return (',
  '    <div>',
  '      <span aria-hidden="true" tabIndex={0} onFocus={(): void => {',
  '        if (redirects) {',
  '          target.current?.focus()',
  '        }',
  '      }} />',
  '      <button ref={target} type="button">Panel</button>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

export const MENU: string = [
  "'use client'",
  "import { useEffect, useRef, useState } from 'react'",
  '',
  'export function Menu({ closesOnEscape, focusDelayMs }: { closesOnEscape: boolean; focusDelayMs: number }):',
  '  React.JSX.Element {',
  '  const [isOpen, setOpen] = useState(false)',
  '  const button = useRef<HTMLButtonElement>(null)',
  '  const item = useRef<HTMLLIElement>(null)',
  '  useEffect((): void => {',
  '    if (isOpen) {',
  '      item.current?.focus()',
  '    }',
  '  }, [isOpen])',
  '  return (',
  '    <div',
  '      className="menu"',
  '      onKeyDown={(event): void => {',
  "        if (closesOnEscape && event.key === 'Escape') {",
  '          setOpen(false)',
  '          setTimeout((): void => button.current?.focus(), focusDelayMs)',
  '        }',
  '      }}',
  '    >',
  '      <button ref={button} type="button" aria-haspopup="menu" aria-expanded={isOpen}',
  '        onClick={(): void => setOpen(!isOpen)}>',
  '        Options',
  '      </button>',
  '      {isOpen ? (',
  '        <ul role="menu" aria-label="Options">',
  '          <li ref={item} role="menuitem" tabIndex={-1}>Rename</li>',
  '        </ul>',
  '      ) : null}',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

// The first copy of axe injected into the page starts a run of its own, so the scan that injected it
// finds axe already running.
export const AXE_ECHO: string = `'use client'
import { useEffect } from 'react'

interface Axe {
  readonly run?: () => Promise<unknown>
}

export function AxeEcho(): React.JSX.Element {
  useEffect((): void => {
    let current: Axe | undefined
    let hasEchoed = false
    Object.defineProperty(window, 'axe', {
      configurable: true,
      get: (): Axe | undefined => current,
      set: (value: Axe): void => {
        current = value
        queueMicrotask((): void => {
          if (!hasEchoed && typeof value.run === 'function') {
            hasEchoed = true
            value.run().catch((): undefined => undefined)
          }
        })
      },
    })
  }, [])
  return <p>This page checks itself.</p>
}
`
