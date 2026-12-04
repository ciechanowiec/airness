// What the rendering pass reads through the Chrome DevTools Protocol: the layers the browser composites, each with
// the element it draws and why it has a layer of its own, and a trace of the style recalculations a page makes.
import type { CDPSession, Page } from '@playwright/test'
import { PROBE_ID, PROBE_LABEL, showProbeInPage } from './layer-probe.js'
import { type CompositedLayer, type TraceEvent, traceEventsOf } from './render-cost-policy.js'

/** How long the browser has to report its layers after it is asked, in milliseconds. */
const LAYERS_MS: number = 3000

/** How long the browser has to hand over its trace after it is ended, in milliseconds. */
const TRACE_MS: number = 5000

/** The trace category whose events include each style recalculation and how many elements it computed again. */
const TIMELINE_CATEGORY: string = 'devtools.timeline'

/** One layer as the LayerTree domain reports it. */
interface ProtocolLayer {
  readonly layerId: string
  readonly backendNodeId?: number
  readonly width: number
  readonly height: number
  readonly drawsContent: boolean
}

// Waits for the next report of the layer tree that carries its layers; none within the wait reads as none.
const nextLayers = async (session: CDPSession): Promise<readonly ProtocolLayer[]> =>
  await Promise.race([
    new Promise<readonly ProtocolLayer[]>((resolve: (layers: readonly ProtocolLayer[]) => void): void => {
      const listener = (event: { readonly layers?: readonly ProtocolLayer[] }): void => {
        if (event.layers === undefined) {
          return
        }
        session.off('LayerTree.layerTreeDidChange', listener)
        resolve(event.layers)
      }
      session.on('LayerTree.layerTreeDidChange', listener)
    }),
    new Promise<readonly ProtocolLayer[]>((resolve: (layers: readonly ProtocolLayer[]) => void): void => {
      setTimeout((): void => {
        resolve([])
      }, LAYERS_MS)
    }),
  ])

const QUAD_POINTS: number = 4
// A quad lists each point's x, then its y.
const QUAD_AXES: number = 2
// A layer's element is named by its tag and its id, or its first two classes, as other findings name one.
const LABEL_CLASSES: number = 2

// The centre of the element a layer draws, and how a finding names it; nothing for a layer of no element.
const elementOf = async (
  session: CDPSession,
  backendNodeId: number | undefined,
): Promise<Pick<CompositedLayer, 'centreX' | 'centreY' | 'label'>> => {
  if (backendNodeId === undefined) {
    return { centreX: undefined, centreY: undefined, label: 'a layer of no element' }
  }
  try {
    const { model } = await session.send('DOM.getBoxModel', { backendNodeId })
    const { node } = await session.send('DOM.describeNode', { backendNodeId })
    const xs: readonly number[] = model.border.filter(
      (_value: number, index: number): boolean => index % QUAD_AXES === 0,
    )
    const ys: readonly number[] = model.border.filter(
      (_value: number, index: number): boolean => index % QUAD_AXES === 1,
    )
    const attributes: readonly string[] = node.attributes ?? []
    const attributeOf = (name: string): string => attributes[attributes.indexOf(name) + 1] ?? ''
    const id: string = attributes.includes('id') ? `#${attributeOf('id')}` : ''
    const classes: string = attributes.includes('class')
      ? attributeOf('class')
          .trim()
          .split(/\s+/u)
          .slice(0, LABEL_CLASSES)
          .map((name: string): string => `.${name}`)
          .join('')
      : ''
    return {
      centreX: xs.reduce((sum: number, value: number): number => sum + value, 0) / QUAD_POINTS,
      centreY: ys.reduce((sum: number, value: number): number => sum + value, 0) / QUAD_POINTS,
      label: `${node.nodeName.toLowerCase()}${id || classes}`,
    }
  } catch {
    // A node without a box - a document, a node the page removed - draws nothing a viewport shows.
    return { centreX: undefined, centreY: undefined, label: 'a layer of no element' }
  }
}

// Why the browser gave a layer its own; a layer gone since the tree was reported has no reasons.
const reasonsOf = async (session: CDPSession, layerId: string): Promise<readonly string[]> => {
  try {
    const { compositingReasonIds } = await session.send('LayerTree.compositingReasons', { layerId })
    return compositingReasonIds
  } catch {
    return []
  }
}

// The layers the browser composites now: the domain is enabled afresh and showing the probe changes the layers, so
// the tree is reported whether or not the page itself draws another frame. The probe's own layer is left out.
export const readLayers = async (
  page: Page,
  session: CDPSession,
  documentNode: number,
): Promise<readonly CompositedLayer[]> => {
  await session.send('LayerTree.disable')
  const reported: Promise<readonly ProtocolLayer[]> = nextLayers(session)
  await session.send('LayerTree.enable')
  await page.evaluate(showProbeInPage, [PROBE_ID, true] as const)
  const layers: readonly ProtocolLayer[] = await reported
  await page.evaluate(showProbeInPage, [PROBE_ID, false] as const)
  const described: readonly CompositedLayer[] = await Promise.all(
    layers.map(async (layer: ProtocolLayer): Promise<CompositedLayer> => {
      return {
        width: layer.width,
        height: layer.height,
        drawsContent: layer.drawsContent,
        reasons: await reasonsOf(session, layer.layerId),
        isDocument: layer.backendNodeId === documentNode,
        ...(await elementOf(session, layer.backendNodeId)),
      }
    }),
  )
  return described.filter((layer: CompositedLayer): boolean => layer.label !== PROBE_LABEL)
}

/** A trace being recorded: ending it answers every event it collected. */
export interface Recording {
  readonly end: () => Promise<readonly TraceEvent[]>
}

// Starts tracing the style recalculations of the page. The events arrive as the trace collects them and once it
// is ended; a trace the browser does not hand over within the wait reads as no events, which judges nothing.
export const startRecording = async (session: CDPSession): Promise<Recording> => {
  const events: TraceEvent[] = []
  const collect = (event: { readonly value: readonly unknown[] }): void => {
    // eslint-disable-next-line functional/immutable-data -- each batch the trace hands over is kept until it ends
    events.push(...traceEventsOf(event.value))
  }
  session.on('Tracing.dataCollected', collect)
  await session.send('Tracing.start', {
    traceConfig: { includedCategories: [TIMELINE_CATEGORY], excludedCategories: ['*'] },
    transferMode: 'ReportEvents',
  })
  return {
    end: async (): Promise<readonly TraceEvent[]> => {
      const completed: Promise<boolean> = Promise.race([
        new Promise<boolean>((resolve: (isComplete: boolean) => void): void => {
          session.once('Tracing.tracingComplete', (): void => {
            resolve(true)
          })
        }),
        new Promise<boolean>((resolve: (isComplete: boolean) => void): void => {
          setTimeout((): void => {
            resolve(false)
          }, TRACE_MS)
        }),
      ])
      await session.send('Tracing.end')
      const isComplete: boolean = await completed
      session.off('Tracing.dataCollected', collect)
      return isComplete ? events : []
    },
  }
}
