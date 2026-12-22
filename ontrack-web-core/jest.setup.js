// antd 6 observes the size of more of its components (Select, Tabs, Space.Compact...) than antd 5
// did, through `ResizeObserver`, which jsdom does not implement (#1852). Nothing under test depends
// on a resize ever being reported, so an observer that never fires is enough.
if (typeof window !== 'undefined' && !window.ResizeObserver) {
    window.ResizeObserver = class ResizeObserver {
        observe() {
        }

        unobserve() {
        }

        disconnect() {
        }
    }
}

// `@rc-component/form` (antd 6's `Form`) defers its watchers to a macro task through a
// `MessageChannel`, which jest-environment-jsdom does not expose. A timeout is the same macro task.
if (typeof window !== 'undefined' && !window.MessageChannel) {
    window.MessageChannel = class MessageChannel {
        constructor() {
            this.port1 = {onmessage: null}
            this.port2 = {
                postMessage: (data) => setTimeout(() => this.port1.onmessage?.({data}), 0),
            }
        }
    }
}

// jsdom 31 implements enough of CSS animations (`AnimationEvent`, `TransitionEvent`, the
// `animation` and `transition` style properties and their `webkit` forms) for antd's motion
// library to conclude that animations run; jsdom 20 did not. They do not run: jsdom never fires
// `animationend` nor `transitionend`, so a Modal's content would mount one commit late and a
// Popover would never finish closing (#2289). The motion is turned off, as under jsdom 20.
jest.mock('@rc-component/motion/lib/util/motion', () => ({
    ...jest.requireActual('@rc-component/motion/lib/util/motion'),
    supportTransition: false,
}))
