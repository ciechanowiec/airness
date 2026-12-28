// Which forms of a page are sent to see what their refusal shows, and what names one of them in a finding.

/** A form of the page that htmx posts, by its place among the forms of the document. */
export interface PostedForm {
  readonly index: number
  readonly address: string
}

/**
 * The kind of a form, told by the address it asks.
 * @param address the address, as the form names it.
 * @returns the address with what differs from one record to the next left out.
 */
export const formTemplate = (address: string): string =>
  address.replace(/\?.*/su, '').replaceAll(/[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}|\d+/giu, '*')

/**
 * The forms to send, so that a form repeated in every row of a list is sent once.
 * @param forms the forms of the page that htmx posts.
 * @returns the first form of each kind.
 */
export const distinctForms = (forms: readonly PostedForm[]): readonly PostedForm[] => {
  const templates: readonly string[] = forms.map((form: PostedForm): string => formTemplate(form.address))
  return forms.filter(
    (form: PostedForm, position: number): boolean => templates.indexOf(formTemplate(form.address)) === position,
  )
}
