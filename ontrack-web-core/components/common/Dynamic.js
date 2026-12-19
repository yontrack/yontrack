import {Spin} from "antd";
import {lazy, Suspense, useMemo} from "react";
import {ErrorBoundary} from "react-error-boundary";
import InlineError from "@components/common/InlineError";

// See https://react.dev/reference/react/lazy

/**
 * Imports a component by its path under `components/`.
 *
 * Whatever loads a component by a key goes through this import - `Dynamic` below, the blocks of a
 * widget view - so that the bundler keeps one context for all of them.
 */
export const importDynamic = (path) => import(`../${path}`)

function LoadingError({path}) {
    return <InlineError message={`Could not load dynamic component at ${path}. This is a defect.`}/>
}

export default function useDynamic({path, props}, dependencies = []) {

    // eslint-disable-next-line react-hooks/exhaustive-deps
    const Component = useMemo(() => lazy(() => importDynamic(path)), [path])

    const logError = (error) => {
        console.log(error)
    }

    return (
        <ErrorBoundary
            fallback={<LoadingError path={path}/>}
            onError={logError}
        >
            <Suspense
                fallback={
                    <Spin size="small"/>
                }
            >
                <Component {...props}/>
            </Suspense>
        </ErrorBoundary>
    )

}

export function Dynamic({path, props, dependencies = []}) {
    return (
        <>
            {
                useDynamic({path, props}, dependencies)
            }
        </>
    )
}
