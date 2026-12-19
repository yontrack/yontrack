/**
 * Saves a draft automatically: the last content only, once the author has stopped changing it for
 * `delay` milliseconds, and never two saves at once - so that an older content never lands after
 * a newer one.
 *
 * @param save Saves a content: `(content) => Promise`. A rejection is a failed save.
 * @param delay How long the author must have stopped, in milliseconds
 * @param onStatus Called with `{state}` on each step: `pending` (a content is waiting), `saving`,
 * `saved`, or `error` with its `message`
 * @return `{schedule(content), flush()}` - `flush` saves at once what is waiting and returns a
 * promise which is done when nothing is being saved any longer. It never rejects.
 */
export const createDraftSaver = ({save, delay = 600, onStatus}) => {

    const NOTHING = {}

    let waiting = NOTHING
    let timer = null
    // The save which is running, `null` when there is none
    let running = null

    const status = (value) => onStatus?.(value)

    const run = async (content) => {
        status({state: "saving"})
        try {
            await save(content)
            // A newer content is on its way: its own save tells how it ended
            if (waiting === NOTHING) status({state: "saved"})
        } catch (error) {
            status({state: "error", message: error?.message ?? String(error)})
        }
    }

    const start = () => {
        if (timer) {
            clearTimeout(timer)
            timer = null
        }
        // What is waiting is saved when the running save ends
        if (running || waiting === NOTHING) return
        const content = waiting
        waiting = NOTHING
        running = run(content).then(() => {
            running = null
            start()
        })
    }

    const settled = async () => {
        while (running) await running
    }

    return {
        schedule: (content) => {
            waiting = content
            status({state: "pending"})
            if (timer) clearTimeout(timer)
            timer = setTimeout(start, delay)
        },
        flush: () => {
            start()
            return settled()
        },
    }
}
