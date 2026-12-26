import {useRouter} from "next/router";
import MainLayout from "@components/layouts/MainLayout";
import BuildFindingsView from "@components/extension/findings/build/BuildFindingsView";

export default function BuildFindingsPage() {
    const router = useRouter()
    const {id} = router.query

    return (
        <>
            <main>
                <MainLayout>
                    <BuildFindingsView id={Number(id)}/>
                </MainLayout>
            </main>
        </>
    )
}
