import {Input, InputNumber, Select, Space, Switch} from "antd";
import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";
import SelectProject from "@components/projects/SelectProject";
import SelectBranch from "@components/branches/SelectBranch";
import SelectPromotionLevel from "@components/promotionLevels/SelectPromotionLevel";
import SelectValidationStamp from "@components/validationStamps/SelectValidationStamp";

/**
 * The input of the value of a variable of a widget definition, by the type of the variable. It
 * is a form control: `value` and `onChange`.
 *
 * The value of an entity is an object of names - `{project}`, `{project, branch}` or
 * `{project, branch, name}` - edited with the selectors of the rest of the UI.
 *
 * @param variable Variable of the definition
 */
export default function WidgetVariableInput({variable, value, onChange, id}) {
    const testId = `widget-variable-${variable.name}`
    switch (variable.type) {
        case 'STRING':
            return <Input
                id={id}
                data-testid={testId}
                value={value}
                onChange={e => onChange?.(e.target.value)}
            />
        case 'NUMBER':
            return <InputNumber
                id={id}
                data-testid={testId}
                value={value}
                onChange={onChange}
            />
        case 'BOOLEAN':
            return <Switch
                id={id}
                data-testid={testId}
                checked={value === true}
                onChange={onChange}
            />
        case 'CHOICE':
            return <Select
                id={id}
                data-testid={testId}
                value={value}
                onChange={newValue => onChange?.(newValue ?? null)}
                allowClear={!variable.required}
                options={(variable.choices ?? []).map(choice => ({value: choice, label: choice}))}
                style={{minWidth: '12em'}}
            />
        case 'PROJECT':
        case 'BRANCH':
        case 'PROMOTION_LEVEL':
        case 'VALIDATION_STAMP':
            return <WidgetVariableEntityInput
                id={id}
                type={variable.type}
                value={value}
                onChange={onChange}
            />
        default:
            return null
    }
}

/**
 * Selection of an entity by name: its project, then its branch, then its own name.
 */
function WidgetVariableEntityInput({id, type, value, onChange}) {

    const project = value?.project
    const branch = value?.branch
    const withBranch = type !== 'PROJECT'
    const withName = type === 'PROMOTION_LEVEL' || type === 'VALIDATION_STAMP'

    // Selecting a parent drops what was selected under it
    const setProject = (name) => onChange?.(name ? {project: name} : null)
    const setBranch = (name) => onChange?.(name ? {project, branch: name} : {project})
    const setName = (name) => onChange?.(name ? {project, branch, name} : {project, branch})

    // The selectors of a promotion level and of a validation stamp need the branch itself
    const hasBranch = withName && !!(project && branch)
    const {data: loadedBranch} = useQuery(
        gql`
            query WidgetVariableBranch($project: String!, $branch: String!) {
                branches(project: $project, name: $branch) {
                    id
                    name
                }
            }
        `,
        {
            variables: {project, branch},
            deps: [project, branch],
            condition: hasBranch,
            dataFn: data => data.branches?.[0],
        }
    )
    const selectedBranch = hasBranch && loadedBranch?.name === branch ? loadedBranch : null

    return (
        <Space wrap>
            <SelectProject
                id={id}
                value={project}
                onChange={setProject}
            />
            {
                withBranch &&
                <SelectBranch
                    project={project}
                    value={branch}
                    onChange={setBranch}
                    disabled={!project}
                />
            }
            {
                type === 'PROMOTION_LEVEL' &&
                <SelectPromotionLevel
                    branch={selectedBranch}
                    disabled={!selectedBranch}
                    useName={true}
                    allowClear={true}
                    value={value?.name}
                    onChange={setName}
                />
            }
            {
                type === 'VALIDATION_STAMP' &&
                <SelectValidationStamp
                    branch={selectedBranch}
                    disabled={!selectedBranch}
                    useName={true}
                    allowClear={true}
                    value={value?.name}
                    onChange={setName}
                    width="12em"
                />
            }
        </Space>
    )
}
