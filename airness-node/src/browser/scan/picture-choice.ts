// The files the pictures of a page show once its window is resized.
//
// WebKit keeps the file a picture chose at one width when the window grows and passes no breakpoint of its `sizes`, so a page scanned in place at the next
// width showed a picture stretched, which no reader who opens the page at that width is shown. Chromium and Firefox
// choose again by themselves.
import type { Page } from '@playwright/test'

interface Chooser {
  readonly getAttribute: (name: string) => string | null
  readonly setAttribute: (name: string, value: string) => void
  readonly removeAttribute: (name: string) => void
}

declare const document: { readonly querySelectorAll: (selectors: string) => ArrayLike<Chooser> }

// Taken away and given back, a `srcset` has its picture choose anew for the window as it is. The same value written over
// it changes nothing. A picture asks for its file only after the script, so nothing is fetched in between.
const chooseInPage = (): void => {
  const choosers: readonly Chooser[] = Array.from(document.querySelectorAll('img[srcset], picture > source[srcset]'))
  for (const chooser of choosers) {
    const files: string = chooser.getAttribute('srcset') ?? ''
    chooser.removeAttribute('srcset')
    chooser.setAttribute('srcset', files)
  }
}

/**
 * Have every picture choose its file for the window as it is, in the engine that doesn't by itself.
 * @param page the page, resized.
 * @param engine the engine the page is open in.
 */
export const choosePictures = async (page: Page, engine: string): Promise<void> => {
  if (engine === 'webkit') {
    await page.evaluate(chooseInPage)
  }
}
