import {useEffect, useState} from "react";
import {Tooltip} from "antd";
import {actionClassName} from "@components/common/ClassUtils";

/**
 * Data URLs of the images already asked for, per REST URI: one fetch per image and per page, however
 * many icons show it - a branch of 50 builds with 3 medals each shows 3 images, not 150. The URI
 * carries the refresh key of the icon, so a replaced image is a new entry. A failed fetch is
 * forgotten, so that the next icon tries again.
 */
const dataUrls = new Map()

const fetchDataUrl = (restUri) => {
    let entry = dataUrls.get(restUri)
    if (!entry) {
        entry = {
            promise: fetch(restUri, {
                method: 'GET',
                headers: {
                    'Accept': 'application/json',
                }
            }).then(res => {
                if (res.ok) {
                    return res.json()
                } else {
                    console.error(res)
                    throw new Error(`Issue with proxy image at ${restUri}`);
                }
            }).then(({dataURL}) => {
                entry.value = dataURL
                return dataURL
            }).catch(error => {
                dataUrls.delete(restUri)
                throw error
            })
        }
        dataUrls.set(restUri, entry)
    }
    return entry
}

/**
 * Only for the tests: forgets every image fetched so far.
 */
export const clearProxyImageCache = () => dataUrls.clear()

/**
 * This renders an image using a call to the REST API.
 *
 * Its box is there from the first render, image or not yet (#2190): an icon growing from nothing
 * once its image arrives reflows whatever holds it - every column of the builds matrix, a popover.
 */
export default function ProxyImage({id, restUri, alt, width, height, onClick, tooltipText, disabled = false}) {

    // An image already fetched on the page is there at once
    const [dataUrl, setDataUrl] = useState(() => restUri ? dataUrls.get(restUri)?.value ?? '' : '')

    useEffect(() => {
        if (restUri) {
            const entry = fetchDataUrl(restUri)
            if (entry.value) {
                setDataUrl(entry.value)
            } else {
                let current = true
                entry.promise.then(value => {
                    if (current) setDataUrl(value)
                }).catch(() => {
                    // Already logged, the box stays empty
                })
                return () => {
                    current = false
                }
            }
        }
    }, [restUri])

    const style = {width: `${width}px`, height: `${height}px`}

    return (
        <>
            {
                dataUrl ?
                    <Tooltip title={tooltipText}>
                        <img
                            data-testid={id}
                            src={dataUrl}
                            alt={alt}
                            style={style}
                            onClick={onClick}
                            className={actionClassName(onClick, disabled)}
                        />
                    </Tooltip> :
                    <span
                        aria-hidden="true"
                        style={{...style, display: 'inline-block', verticalAlign: 'middle'}}
                    />
            }
        </>
    )
}
