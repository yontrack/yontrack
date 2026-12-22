// The jsdom environment of the Jest tests, on the jsdom version `package.json` declares (#2289).
//
// jest-environment-jsdom pins its own jsdom: 30.x still ships jsdom 26, whose parse5 7 carries
// CVE-2026-133245, fixed in parse5 8 only. Jest publishes the environment without its jsdom, as
// @jest/environment-jsdom-abstract, precisely so that a project can pass the jsdom it wants.
const BaseJSDOMEnvironment = require('@jest/environment-jsdom-abstract').default
const jsdom = require('jsdom')

class JSDOMEnvironment extends BaseJSDOMEnvironment {
    constructor(config, context) {
        super(config, context, jsdom)
    }
}

module.exports = JSDOMEnvironment
