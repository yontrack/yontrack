import React from "react";
import {render, screen, waitFor} from "@testing-library/react";
import '@testing-library/jest-dom';
import ProxyImage, {clearProxyImageCache} from "@components/common/ProxyImage";

const DATA_URL = 'data:image/png;base64,AAAA'

let answer
beforeEach(() => {
    clearProxyImageCache()
    // Held until the test lets it go
    global.fetch = jest.fn(() => new Promise(resolve => {
        answer = () => resolve({ok: true, json: () => Promise.resolve({dataURL: DATA_URL})})
    }))
})

describe('ProxyImage', () => {

    it('holds its box while the image loads (#2190)', () => {
        const {container} = render(<ProxyImage id="icon" restUri="/images/1" alt="icon" width={24} height={24}/>)
        expect(screen.queryByTestId('icon')).not.toBeInTheDocument()
        const box = container.querySelector('span')
        expect(box).toHaveStyle({width: '24px', height: '24px', display: 'inline-block'})
    })

    it('shows the image in the same box once loaded', async () => {
        const {container} = render(<ProxyImage id="icon" restUri="/images/1" alt="icon" width={24} height={24}/>)
        answer()
        await waitFor(() => expect(screen.getByTestId('icon')).toHaveAttribute('src', DATA_URL))
        expect(screen.getByTestId('icon')).toHaveStyle({width: '24px', height: '24px'})
        expect(container.querySelector('span[aria-hidden]')).not.toBeInTheDocument()
    })

    it('fetches an image once, however many icons show it', async () => {
        render(<>
            <ProxyImage id="first" restUri="/images/1" alt="icon" width={24} height={24}/>
            <ProxyImage id="second" restUri="/images/1" alt="icon" width={24} height={24}/>
        </>)
        answer()
        await waitFor(() => expect(screen.getByTestId('second')).toHaveAttribute('src', DATA_URL))
        expect(screen.getByTestId('first')).toHaveAttribute('src', DATA_URL)
        expect(global.fetch).toHaveBeenCalledTimes(1)
    })

    it('shows an image already fetched on the page from its first render', async () => {
        const first = render(<ProxyImage id="first" restUri="/images/1" alt="icon" width={24} height={24}/>)
        answer()
        await waitFor(() => expect(screen.getByTestId('first')).toHaveAttribute('src', DATA_URL))
        first.unmount()

        render(<ProxyImage id="again" restUri="/images/1" alt="icon" width={24} height={24}/>)
        // Not waited for: there from the first render
        expect(screen.getByTestId('again')).toHaveAttribute('src', DATA_URL)
        expect(global.fetch).toHaveBeenCalledTimes(1)
    })

    it('fetches a replaced image again', async () => {
        const {rerender} = render(<ProxyImage id="icon" restUri="/images/1?key=0" alt="icon" width={24} height={24}/>)
        answer()
        await waitFor(() => expect(screen.getByTestId('icon')).toBeInTheDocument())
        rerender(<ProxyImage id="icon" restUri="/images/1?key=1" alt="icon" width={24} height={24}/>)
        expect(global.fetch).toHaveBeenCalledTimes(2)
    })

    it('tries again after a failed fetch', async () => {
        global.fetch = jest.fn(() => Promise.resolve({ok: false}))
        jest.spyOn(console, 'error').mockImplementation(() => {})
        const first = render(<ProxyImage id="icon" restUri="/images/1" alt="icon" width={24} height={24}/>)
        await waitFor(() => expect(global.fetch).toHaveBeenCalledTimes(1))
        // The failure settles before the next icon asks
        await new Promise(resolve => setTimeout(resolve, 0))
        first.unmount()
        render(<ProxyImage id="icon" restUri="/images/1" alt="icon" width={24} height={24}/>)
        expect(global.fetch).toHaveBeenCalledTimes(2)
        await new Promise(resolve => setTimeout(resolve, 0))
        console.error.mockRestore()
    })
})
