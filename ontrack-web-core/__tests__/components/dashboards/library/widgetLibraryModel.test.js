import {
    deleteConfirmationText,
    draftOrigin,
    libraryDrafts,
    publishedDefinitions,
} from "@components/dashboards/library/widgetLibraryModel";

const definitions = [
    {id: "p-1", name: "Builds", state: "PUBLISHED", scope: "SHARED", draftOf: null},
    {id: "d-1", name: "Builds v2", state: "DRAFT", scope: "PRIVATE", draftOf: "p-1"},
    {id: "d-2", name: "Brand new", state: "DRAFT", scope: "PRIVATE", draftOf: null},
    {id: "p-2", name: "Promotions", state: "PUBLISHED", scope: "PRIVATE", draftOf: null},
    {id: "d-3", name: "Orphan", state: "DRAFT", scope: "PRIVATE", draftOf: "gone"},
]

describe("widgetLibraryModel", () => {

    it("keeps the published definitions, in the order of the server", () => {
        expect(publishedDefinitions(definitions).map(it => it.id)).toEqual(["p-1", "p-2"])
    })

    it("tolerates no list at all", () => {
        expect(publishedDefinitions(null)).toEqual([])
        expect(libraryDrafts(undefined)).toEqual([])
    })

    it("gives each draft the published definition it was opened on", () => {
        expect(libraryDrafts(definitions).map(({id, origin}) => ({id, origin}))).toEqual([
            {id: "d-1", origin: {kind: "edit", definition: definitions[0]}},
            {id: "d-2", origin: {kind: "new"}},
            {id: "d-3", origin: {kind: "edit", definition: null}},
        ])
    })

    it("says where a draft comes from", () => {
        expect(draftOrigin({kind: "new"})).toEqual("New definition")
        expect(draftOrigin({kind: "edit", definition: {name: "Builds"}})).toEqual('Changes to "Builds"')
        expect(draftOrigin({kind: "edit", definition: null})).toEqual("Changes to a published definition")
    })

    it("says what deleting removes", () => {
        expect(deleteConfirmationText({name: "Brand new", state: "DRAFT", draftOf: null}))
            .toEqual('Do you really want to delete the "Brand new" draft?')
        expect(deleteConfirmationText({name: "Builds v2", state: "DRAFT", draftOf: "p-1"}))
            .toEqual('Do you really want to delete the "Builds v2" draft? The published definition it was opened on is kept as it is.')
        expect(deleteConfirmationText({name: "Builds", state: "PUBLISHED", draft: null}))
            .toEqual('Do you really want to delete the "Builds" widget definition?')
        expect(deleteConfirmationText({name: "Builds", state: "PUBLISHED", draft: {id: "d-1"}}))
            .toEqual('Do you really want to delete the "Builds" widget definition? Your draft opened on it is deleted with it.')
    })

})
