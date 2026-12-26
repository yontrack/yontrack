import {NextResponse} from "next/server";
import {download} from "@/app/api/protected/downloads/downloads";

/**
 * Export of the findings of a project (#2300) as a SARIF, HTML or CSV attachment, the format and the
 * filter of the findings page being passed on to the backend as the query string of the request.
 */
export async function GET(request, props) {
    const params = await props.params
    // Only a project ID goes into the URI of the backend
    if (!/^\d+$/.test(params.id)) {
        return NextResponse.json({error: "Not a project ID"}, {status: 400})
    }
    return await download({
        uri: `rest/extension/findings/project/${params.id}/export`,
        searchParams: new URL(request.url).searchParams,
    })
}
