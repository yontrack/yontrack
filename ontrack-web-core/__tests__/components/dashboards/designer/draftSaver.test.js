import {createDraftSaver} from "@components/dashboards/designer/draftSaver";

/**
 * A `save` whose calls are finished by the test.
 */
const controlledSave = () => {
    const calls = []
    const save = jest.fn((content) => new Promise((resolve, reject) => {
        calls.push({content, resolve, reject})
    }))
    return {save, calls}
}

describe("createDraftSaver", () => {

    beforeEach(() => {
        jest.useFakeTimers()
    })

    afterEach(() => {
        jest.useRealTimers()
    })

    it("saves the last content only, once the author has stopped changing it", async () => {
        const {save, calls} = controlledSave()
        const statuses = []
        const saver = createDraftSaver({save, delay: 500, onStatus: status => statuses.push(status.state)})

        saver.schedule("a")
        jest.advanceTimersByTime(300)
        saver.schedule("ab")
        jest.advanceTimersByTime(300)
        expect(save).not.toHaveBeenCalled()

        jest.advanceTimersByTime(200)
        expect(save).toHaveBeenCalledTimes(1)
        expect(save).toHaveBeenCalledWith("ab")

        calls[0].resolve()
        await saver.flush()
        expect(statuses).toEqual(["pending", "pending", "saving", "saved"])
    })

    it("never runs two saves at once: a content changed while saving is saved after", async () => {
        const {save, calls} = controlledSave()
        const saver = createDraftSaver({save, delay: 500})

        saver.schedule("a")
        jest.advanceTimersByTime(500)
        saver.schedule("b")
        jest.advanceTimersByTime(500)
        // The first save is still running
        expect(save).toHaveBeenCalledTimes(1)

        calls[0].resolve()
        await Promise.resolve()
        await Promise.resolve()
        expect(save).toHaveBeenCalledTimes(2)
        expect(save).toHaveBeenLastCalledWith("b")
        calls[1].resolve()
        await saver.flush()
    })

    it("flushing saves at once what is waiting, and waits for it", async () => {
        const {save, calls} = controlledSave()
        const saver = createDraftSaver({save, delay: 500})

        saver.schedule("a")
        let flushed = false
        const flushing = saver.flush().then(() => {
            flushed = true
        })
        expect(save).toHaveBeenCalledWith("a")
        await Promise.resolve()
        expect(flushed).toBe(false)

        calls[0].resolve()
        await flushing
        expect(flushed).toBe(true)
        // Nothing is saved twice
        jest.advanceTimersByTime(1000)
        expect(save).toHaveBeenCalledTimes(1)
    })

    it("flushing with nothing to save saves nothing", async () => {
        const {save} = controlledSave()
        const saver = createDraftSaver({save, delay: 500})
        await saver.flush()
        expect(save).not.toHaveBeenCalled()
    })

    it("tells when a save failed, and saves the next content all the same", async () => {
        const {save, calls} = controlledSave()
        const statuses = []
        const saver = createDraftSaver({save, delay: 500, onStatus: status => statuses.push(status)})

        saver.schedule("a")
        jest.advanceTimersByTime(500)
        calls[0].reject(new Error("No connection"))
        await saver.flush()
        expect(statuses[statuses.length - 1]).toEqual({state: "error", message: "No connection"})

        saver.schedule("b")
        jest.advanceTimersByTime(500)
        calls[1].resolve()
        await saver.flush()
        expect(statuses[statuses.length - 1]).toEqual({state: "saved"})
    })
})
