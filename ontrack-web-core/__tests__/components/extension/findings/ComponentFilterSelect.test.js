import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import ProjectFindingsFilter from "@components/extension/findings/project/ProjectFindingsFilter"
import BuildFindingsFilter from "@components/extension/findings/build/BuildFindingsFilter"

// #2302 - the Component select of the filters of the findings

describe('the Component select', () => {

    it('is hidden for a project without any tagged scan', () => {
        render(<ProjectFindingsFilter filter={{}} components={[]} onChange={() => {}}/>)
        expect(screen.getByTestId('findings-filter-severity')).toBeInTheDocument()
        expect(screen.queryByTestId('findings-filter-component')).not.toBeInTheDocument()
    })

    it('is shown for a project with components', () => {
        render(<ProjectFindingsFilter filter={{}} components={['frontend', 'backend']} onChange={() => {}}/>)
        expect(screen.getByTestId('findings-filter-component')).toBeInTheDocument()
        expect(screen.getByLabelText('Component')).toBeInTheDocument()
    })

    it('shows No component when the filter says so', () => {
        render(<BuildFindingsFilter filter={{noComponent: true}} components={['frontend']} onChange={() => {}}/>)
        expect(screen.getByTestId('findings-filter-component')).toHaveTextContent('No component')
    })

    it('shows the component of the filter', () => {
        render(<BuildFindingsFilter filter={{component: 'backend'}} components={['frontend', 'backend']} onChange={() => {}}/>)
        expect(screen.getByTestId('findings-filter-component')).toHaveTextContent('backend')
    })
})
