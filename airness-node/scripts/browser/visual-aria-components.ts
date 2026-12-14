// The client components of the visual fixture that the keyboard rules of the WAI-ARIA patterns judge: a
// dialog and a tab list, each in a defective and a repaired form; two dialogs whose layout the dialog
// reflow pass judges, too wide for a phone or fitted to it; and a dialog laid over the text of the page,
// see-through or covering it.

/**
 * A modal dialog by role that moves focus in when it opens. Unrepaired, it neither traps Tab nor answers
 * Escape; its opener still toggles it, which is how the sweep closes it again. Repaired, it does both, beside
 * a native modal dialog and an alert dialog an invoker command opens, which the browser keeps right itself.
 */
export const DIALOGS: string = [
  "'use client'",
  "import { type KeyboardEvent, useEffect, useRef, useState } from 'react'",
  '',
  'export function Dialogs({ isRepaired }: { isRepaired: boolean }): React.JSX.Element {',
  '  const [isOpen, setOpen] = useState(false)',
  '  const opener = useRef<HTMLButtonElement>(null)',
  '  const first = useRef<HTMLButtonElement>(null)',
  '  const last = useRef<HTMLButtonElement>(null)',
  '  const native = useRef<HTMLDialogElement>(null)',
  '  const invoker = useRef<HTMLButtonElement>(null)',
  '  useEffect((): void => {',
  '    if (isOpen) {',
  '      first.current?.focus()',
  '    }',
  '  }, [isOpen])',
  '  useEffect((): void => {',
  "    invoker.current?.setAttribute('commandfor', 'help-dialog')",
  "    invoker.current?.setAttribute('command', 'show-modal')",
  '  }, [])',
  '  const close = (): void => {',
  '    setOpen(false)',
  '    opener.current?.focus()',
  '  }',
  '  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {',
  "    if (event.key === 'Escape') {",
  '      close()',
  "    } else if (event.key === 'Tab') {",
  '      const edge = event.shiftKey ? first.current : last.current',
  '      if (document.activeElement === edge) {',
  '        event.preventDefault()',
  '        ;(event.shiftKey ? last.current : first.current)?.focus()',
  '      }',
  '    }',
  '  }',
  '  return (',
  '    <div>',
  '      <button ref={opener} type="button" aria-haspopup="dialog" aria-expanded={isOpen}',
  '        onClick={(): void => setOpen(!isOpen)}>',
  '        Open settings',
  '      </button>',
  '      {isOpen ? (',
  '        <div role="dialog" aria-modal="true" aria-label="Settings" className="settings"',
  '          onKeyDown={isRepaired ? onKeyDown : undefined}>',
  '          <button ref={first} type="button">Save</button>',
  '          <button ref={last} type="button" onClick={close}>Close</button>',
  '        </div>',
  '      ) : null}',
  '      {isRepaired ? (',
  '        <>',
  '          <button type="button" aria-haspopup="dialog" onClick={(): void => native.current?.showModal()}>',
  '            Open details',
  '          </button>',
  '          <dialog ref={native} aria-label="Details">',
  '            <button type="button" onClick={(): void => native.current?.close()}>Close details</button>',
  '          </dialog>',
  '          <button ref={invoker} type="button">Open help</button>',
  '          <dialog id="help-dialog" role="alertdialog" aria-label="Help">',
  '            <button type="button">Got it</button>',
  '          </dialog>',
  '        </>',
  '      ) : null}',
  '      <a href="/">After the dialogs</a>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/**
 * Two modal dialogs that answer the keyboard as the dialog pattern asks, one by role and one native, each a fixed
 * panel centred on the screen. Unfitted, each is 34rem wide whatever the screen, so on a phone its text runs past
 * both edges of the viewport; fitted, each narrows to the screen.
 */
export const NOTE_DIALOGS: string = [
  "'use client'",
  "import { type KeyboardEvent, useEffect, useRef, useState } from 'react'",
  '',
  'export function NoteDialogs({ isFitted }: { isFitted: boolean }): React.JSX.Element {',
  '  const [isOpen, setOpen] = useState(false)',
  '  const opener = useRef<HTMLButtonElement>(null)',
  '  const closer = useRef<HTMLButtonElement>(null)',
  '  const native = useRef<HTMLDialogElement>(null)',
  "  const panel = isFitted ? 'note-panel fitted' : 'note-panel'",
  '  useEffect((): void => {',
  '    if (isOpen) {',
  '      closer.current?.focus()',
  '    }',
  '  }, [isOpen])',
  '  const close = (): void => {',
  '    setOpen(false)',
  '    opener.current?.focus()',
  '  }',
  '  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {',
  "    if (event.key === 'Escape') {",
  '      close()',
  "    } else if (event.key === 'Tab') {",
  '      event.preventDefault()',
  '      closer.current?.focus()',
  '    }',
  '  }',
  '  return (',
  '    <div className="note-openers">',
  '      <button ref={opener} type="button" aria-haspopup="dialog" aria-expanded={isOpen}',
  '        onClick={(): void => setOpen(!isOpen)}>',
  '        Open terms',
  '      </button>',
  '      {isOpen ? (',
  '        <div role="dialog" aria-modal="true" aria-label="Terms" className={panel} onKeyDown={onKeyDown}>',
  '          <p>Tickets bought online can be exchanged until the day before the event.</p>',
  '          <button ref={closer} type="button" onClick={close}>Close terms</button>',
  '        </div>',
  '      ) : null}',
  '      <button type="button" aria-haspopup="dialog" onClick={(): void => native.current?.showModal()}>',
  '        Open notes',
  '      </button>',
  '      <dialog ref={native} aria-label="Notes" className={panel}>',
  '        <p>Doors open an hour before the first performance of the evening.</p>',
  '        <button type="button" onClick={(): void => native.current?.close()}>Close notes</button>',
  '      </dialog>',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

// Lines enough to fill the height of every viewport the sweep resizes to, at the widest of them.
const ARTICLE_LINE_COUNT: number = 60

// The page's own text, one line under another, which the notice dialog is laid over.
const ARTICLE_LINES: string = Array.from(
  { length: ARTICLE_LINE_COUNT },
  (_unused: unknown, line: number): string =>
    `        <p>Line ${String(line + 1)} of the article sets out what the reader agrees to, in plain words</p>`,
).join('\n')

/**
 * A modal dialog by role that answers the keyboard as the dialog pattern asks, a fixed panel fitted to the screen
 * and centred over a column of the page's own text. See-through, its text is set over the page's at every width, so
 * the dialog reflow pass finds the two overlapping, which it can only by measuring the page text beneath the dialog
 * beside the dialog itself; opaque, the panel covers the page's text.
 */
export const NOTICE_DIALOG: string = [
  "'use client'",
  "import { type KeyboardEvent, useEffect, useRef, useState } from 'react'",
  '',
  'export function NoticeDialog({ isOpaque }: { isOpaque: boolean }): React.JSX.Element {',
  '  const [isOpen, setOpen] = useState(false)',
  '  const opener = useRef<HTMLButtonElement>(null)',
  '  const closer = useRef<HTMLButtonElement>(null)',
  '  useEffect((): void => {',
  '    if (isOpen) {',
  '      closer.current?.focus()',
  '    }',
  '  }, [isOpen])',
  '  const close = (): void => {',
  '    setOpen(false)',
  '    opener.current?.focus()',
  '  }',
  '  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {',
  "    if (event.key === 'Escape') {",
  '      close()',
  "    } else if (event.key === 'Tab') {",
  '      event.preventDefault()',
  '      closer.current?.focus()',
  '    }',
  '  }',
  '  return (',
  '    <div>',
  '      <button ref={opener} type="button" aria-haspopup="dialog" aria-expanded={isOpen}',
  '        onClick={(): void => setOpen(!isOpen)}>',
  '        Open notice',
  '      </button>',
  '      <div className="article-lines">',
  ARTICLE_LINES,
  '      </div>',
  '      {isOpen ? (',
  '        <div role="dialog" aria-modal="true" aria-label="Notice"',
  "          className={isOpaque ? 'note-panel fitted' : 'note-panel fitted see-through'} onKeyDown={onKeyDown}>",
  '          <p>This notice is laid over the article text, which a reader should not see through it.</p>',
  '          <button ref={closer} type="button" onClick={close}>Close notice</button>',
  '        </div>',
  '      ) : null}',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/** A tab list of buttons: unrepaired, each is a Tab stop and no arrow key moves among them. */
export const TABS: string = [
  "'use client'",
  "import { type KeyboardEvent, useRef, useState } from 'react'",
  '',
  "const LABELS: readonly string[] = ['Overview', 'Results', 'Fixtures']",
  '',
  'export function Tabs({ isRoving }: { isRoving: boolean }): React.JSX.Element {',
  '  const [selected, setSelected] = useState(0)',
  '  const tabs = useRef<(HTMLButtonElement | null)[]>([])',
  '  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {',
  "    const step = event.key === 'ArrowRight' ? 1 : event.key === 'ArrowLeft' ? -1 : 0",
  '    if (step !== 0) {',
  '      const next = (selected + step + LABELS.length) % LABELS.length',
  '      setSelected(next)',
  '      tabs.current[next]?.focus()',
  '    }',
  '  }',
  '  return (',
  '    <div>',
  '      <div role="tablist" aria-label="Fixture tabs" className="tabs" onKeyDown={isRoving ? onKeyDown : undefined}>',
  '        {LABELS.map((label: string, index: number) => (',
  '          <button key={label} ref={(element) => { tabs.current[index] = element }} type="button" role="tab"',
  '            id={"tab-" + String(index)} aria-selected={index === selected} aria-controls={"panel-" + String(index)}',
  '            tabIndex={isRoving && index !== selected ? -1 : 0} onClick={(): void => setSelected(index)}>',
  '            {label}',
  '          </button>',
  '        ))}',
  '      </div>',
  '      {LABELS.map((label: string, index: number) => (',
  '        <div key={label} role="tabpanel" id={"panel-" + String(index)} aria-labelledby={"tab-" + String(index)}',
  '          hidden={index !== selected}>',
  '          <p>{label} panel</p>',
  '        </div>',
  '      ))}',
  '    </div>',
  '  )',
  '}',
  '',
].join('\n')

/** The client components above, by the name a page renders them under. */
export const ARIA_COMPONENTS: Readonly<Record<string, string>> = {
  Dialogs: DIALOGS,
  NoteDialogs: NOTE_DIALOGS,
  NoticeDialog: NOTICE_DIALOG,
  Tabs: TABS,
}

/** A page's body in each mode. */
interface AriaVariant {
  readonly defect: string
  readonly valid: string
}

/** Each WAI-ARIA rule's page, in both modes, by its route. */
export const ARIA_PAGES: Readonly<Record<string, AriaVariant>> = {
  // A modal dialog by role that lets Tab out and ignores Escape. The repair traps Tab and closes on Escape,
  // beside a native modal dialog and one an invoker command opens, which the browser keeps right itself.
  'dialog-keyboard': { defect: '<Dialogs isRepaired={false} />', valid: '<Dialogs isRepaired={true} />' },
  // Two dialogs, by role and native, wider than a phone, whose text the dialog reflow pass finds past the edges of
  // the viewport across the narrow widths; the repair narrows each to the screen.
  'dialog-reflow': { defect: '<NoteDialogs isFitted={false} />', valid: '<NoteDialogs isFitted={true} />' },
  // A see-through dialog over the text of a page, whose text the dialog reflow pass finds overlapping the page's
  // across every width; the repair paints the panel, which covers the page's text.
  'dialog-overlap': {
    defect: '<NoticeDialog isOpaque={false} />',
    valid: '<NoticeDialog isOpaque={true} />',
  },
  // A tab list whose every tab is a Tab stop and whose arrow keys do nothing; the repair roves tabindex.
  'composite-keyboard': { defect: '<Tabs isRoving={false} />', valid: '<Tabs isRoving={true} />' },
  'aria-state': {
    defect:
      '<button type="button" aria-expanded="true" aria-controls="details-panel">Details</button>' +
      '<div id="details-panel" hidden><p>More details</p></div>',
    valid:
      '<button type="button" aria-expanded="true" aria-controls="details-panel">Details</button>' +
      '<div id="details-panel"><p>More details</p></div>',
  },
  // A section that opens onto nothing, because what it was meant to show is missing; the repair says so.
  'aria-empty-region': {
    defect:
      '<button type="button" aria-expanded="true" aria-controls="shipping-panel">Shipping</button>' +
      '<div id="shipping-panel"></div>',
    valid:
      '<button type="button" aria-expanded="true" aria-controls="shipping-panel">Shipping</button>' +
      '<div id="shipping-panel"><p>No shipping details yet</p></div>',
  },
  'aria-current': {
    defect:
      '<nav aria-label="Sections" className="sections"><a href="/aria-current">This page</a><a href="/">Home</a></nav>',
    valid:
      '<nav aria-label="Sections" className="sections"><a href="/aria-current" aria-current="page">This page</a>' +
      '<a href="/">Home</a></nav>',
  },
}

/** The layout the tab list and the navigation of these pages share with the settings disclosure. */
export const ARIA_STYLES: string = `
.note-openers { display: flex; flex-wrap: wrap; gap: 16px; }
.note-panel {
  position: fixed; inset: auto; top: 50%; left: 50%; transform: translate(-50%, -50%);
  width: 34rem; max-width: none; margin: 0; padding: 16px; box-sizing: border-box;
  background: #ffffff; color: #111827; border: 2px solid #111827;
}
.note-panel p { margin: 0 0 16px; }
.note-panel.fitted { width: min(34rem, 100% - 2rem); }
.note-panel.see-through { background: transparent; }
.article-lines p { margin: 0; }
.tabs, .sections { display: flex; flex-wrap: wrap; gap: 16px; }
.tabs button, .settings button { margin: 0; }
.tabs { margin-bottom: 16px; }
`
