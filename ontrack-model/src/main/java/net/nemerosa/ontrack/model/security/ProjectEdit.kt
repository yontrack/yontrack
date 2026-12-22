package net.nemerosa.ontrack.model.security

@CoreFunction
interface ProjectEdit :
    ProjectView,
    ProjectConfig,
    ProjectDisable,
    BranchCreate,
    BranchEdit,
    BranchDisable,
    BranchDelete,
    BuildCreate,
    BuildEdit,
    BuildDelete,
    BuildConfig,
    PromotionLevelCreate,
    PromotionLevelEdit,
    PromotionLevelDelete,
    ValidationStampCreate,
    ValidationStampEdit,
    ValidationStampDelete,
    PromotionRunCreate,
    PromotionRunDelete,
    ValidationRunCreate,
    ValidationRunStatusChange,
    ValidationRunStatusCommentEditOwn,
    ValidationRunStatusCommentEdit
