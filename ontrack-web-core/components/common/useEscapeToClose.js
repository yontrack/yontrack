import {useEffect} from "react";

/**
 * Closes a hover card on Escape, wherever the focus is - a card opened by the pointer too (WCAG 1.4.13).
 *
 * @param shown Whether the card is shown: the key is listened to only then
 * @param close Closes the card
 */
export function useEscapeToClose(shown, close) {
    useEffect(() => {
        if (!shown) return undefined
        const onKeyDown = (e) => {
            if (e.key === 'Escape') close()
        }
        document.addEventListener('keydown', onKeyDown)
        return () => document.removeEventListener('keydown', onKeyDown)
    }, [shown, close])
}
