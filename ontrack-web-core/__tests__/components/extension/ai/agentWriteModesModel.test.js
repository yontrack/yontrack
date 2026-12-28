import {agentWriteMode, agentWriteModes, isAboveCeiling, agentChannelLabel} from "@components/extension/ai/agentWriteModesModel"

describe('agentWriteModes', () => {
    it('lists the modes from the most to the least restrictive', () => {
        expect(agentWriteModes.map(it => it.value)).toEqual(['READ_ONLY', 'CONFIRM', 'AUTO'])
    })

    it('tells the modes above a ceiling', () => {
        expect(isAboveCeiling('AUTO', 'CONFIRM')).toBe(true)
        expect(isAboveCeiling('CONFIRM', 'CONFIRM')).toBe(false)
        expect(isAboveCeiling('READ_ONLY', 'READ_ONLY')).toBe(false)
        expect(isAboveCeiling('CONFIRM', 'READ_ONLY')).toBe(true)
        expect(isAboveCeiling('READ_ONLY', 'AUTO')).toBe(false)
    })

    it('offers the confirm mode as any other', () => {
        expect(agentWriteMode('CONFIRM').label).toBe('Confirm')
        expect(agentWriteMode('CONFIRM').description).toContain('Agent actions')
    })
})

test("the names of the channels", () => {
    expect(agentChannelLabel("MCP")).toBe("MCP server")
    expect(agentChannelLabel("CHAT")).toBe("AI chat")
    expect(agentChannelLabel("OTHER")).toBe("OTHER")
})
