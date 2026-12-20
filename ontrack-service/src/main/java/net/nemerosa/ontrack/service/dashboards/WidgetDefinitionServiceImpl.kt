package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.*
import net.nemerosa.ontrack.model.exceptions.AccountNotFoundException
import net.nemerosa.ontrack.model.security.AccountService
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.security.isGlobalFunctionGranted
import net.nemerosa.ontrack.model.structure.ID
import org.springframework.beans.factory.ObjectProvider
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*

/**
 * Who can do what:
 *
 * * [DashboardEdition] - creating, saving, publishing and deleting one's own private definitions
 *   and drafts
 * * [DashboardSharing] - sharing one's own definition, and editing a shared one
 * * [DashboardGlobal] - deleting a shared definition owned by somebody else
 */
@Service
@Transactional
class WidgetDefinitionServiceImpl(
    private val securityService: SecurityService,
    private val widgetDefinitionStorageService: WidgetDefinitionStorageService,
    private val widgetDefinitionValidationService: WidgetDefinitionValidationService,
    private val dashboardStorageService: DashboardStorageService,
    private val accountService: AccountService,
    private val draftListeners: ObjectProvider<WidgetDefinitionDraftListener>,
) : WidgetDefinitionService {

    private val currentAccountId: Int? get() = securityService.currentUser?.account?.id()

    @Transactional(readOnly = true)
    override fun findDefinitions(
        state: WidgetDefinitionState?,
        scope: WidgetDefinitionScope?,
    ): List<WidgetDefinition> =
        widgetDefinitionStorageService.findVisibleDefinitions(currentAccountId)
            .filter { state == null || it.state == state }
            .filter { scope == null || it.scope == scope }
            .sortedWith(compareBy({ it.name }, { it.id }))

    @Transactional(readOnly = true)
    override fun findDefinition(id: String): WidgetDefinition? =
        widgetDefinitionStorageService.findDefinition(id)
            ?.takeIf { it.isVisibleBy(currentAccountId) }

    @Transactional(readOnly = true)
    override fun getDefinition(id: String): WidgetDefinition =
        findDefinition(id) ?: throw WidgetDefinitionNotFoundException(id)

    @Transactional(readOnly = true)
    override fun findDraftOf(id: String): WidgetDefinition? =
        widgetDefinitionStorageService.findDraftOf(id)
            ?.takeIf { it.isVisibleBy(currentAccountId) }

    override fun createDraft(content: WidgetDefinitionContent): WidgetDefinition {
        securityService.checkGlobalFunction(DashboardEdition::class.java)
        return widgetDefinitionStorageService.saveDefinition(
            WidgetDefinition.draft(
                id = UUID.randomUUID().toString(),
                owner = requiredAccountId(),
                content = content,
            )
        )
    }

    override fun saveDraft(id: String, content: WidgetDefinitionContent): WidgetDefinition {
        securityService.checkGlobalFunction(DashboardEdition::class.java)
        // A draft is seen by its author only
        val draft = getDefinition(id)
        // No check of the content, and no event: this is called on every change in the designer
        return widgetDefinitionStorageService.saveDefinition(draft.withContent(content))
    }

    override fun openDraft(id: String): WidgetDefinition {
        val accountId = requiredAccountId()
        // Locking the published definition, so that two drafts are never opened on it
        val published = widgetDefinitionStorageService.findDefinitionForUpdate(id)
            ?.takeIf { it.isVisibleBy(accountId) }
            ?: throw WidgetDefinitionNotFoundException(id)
        checkEdit(published)
        val draft = published.openDraft(id = UUID.randomUUID().toString(), owner = accountId)
        // One draft per definition
        val existing = widgetDefinitionStorageService.findDraftOf(id)
        return when {
            existing == null -> widgetDefinitionStorageService.saveDefinition(draft)
            existing.owner == accountId -> existing
            else -> throw WidgetDefinitionDraftAlreadyOpenException(published)
        }
    }

    override fun publish(id: String): WidgetDefinition {
        securityService.checkGlobalFunction(DashboardEdition::class.java)
        // A draft is seen by its author only
        val draft = getDefinition(id)
        // Publishing is the validation step: a draft with problems stays a draft
        val problems = widgetDefinitionValidationService.validate(draft.content)
        if (problems.isNotEmpty()) {
            throw WidgetDefinitionInvalidException(problems)
        }
        val publishedId = draft.draftOf
        return if (publishedId == null) {
            val published = draft.publish()
            checkName(published)
            draftEnd(draft)
            widgetDefinitionStorageService.saveDefinition(published)
        } else {
            val existing = widgetDefinitionStorageService.findDefinitionForUpdate(publishedId)
                ?.takeIf { it.isVisibleBy(draft.owner) }
                ?: throw WidgetDefinitionNotFoundException(publishedId)
            // The definition may have been shared since the draft was opened
            checkEdit(existing)
            val published = draft.publishOver(existing)
            checkName(published)
            draftEnd(draft)
            widgetDefinitionStorageService.saveDefinition(published)
            widgetDefinitionStorageService.deleteDefinition(draft.id)
            published
        }
    }

    override fun share(id: String): WidgetDefinition {
        securityService.checkGlobalFunction(DashboardSharing::class.java)
        // A private definition is seen by its owner only: nobody shares the definition of another
        val shared = getDefinition(id).share()
        // The name must now be unique for everybody
        checkName(shared)
        return widgetDefinitionStorageService.saveDefinition(shared)
    }

    @Transactional(readOnly = true)
    override fun findPublishedDefinitionByName(name: String): WidgetDefinition? =
        widgetDefinitionStorageService.findVisibleDefinitions(currentAccountId)
            .filter { it.state == WidgetDefinitionState.PUBLISHED && it.name == name }
            // The shared one first
            .minWithOrNull(compareBy({ it.scope != WidgetDefinitionScope.SHARED }, { it.id }))

    override fun importSharedDefinition(content: WidgetDefinitionContent): WidgetDefinition {
        securityService.checkGlobalFunction(DashboardSharing::class.java)
        val accountId = requiredAccountId()
        // Same checks as a publication
        val problems = widgetDefinitionValidationService.validate(content)
        if (problems.isNotEmpty()) {
            throw DashboardWidgetDefinitionInvalidException(content.name, problems)
        }
        val existing = findPublishedDefinitionByName(content.name)
            ?.let { widgetDefinitionStorageService.findDefinitionForUpdate(it.id) }
        val imported = if (existing != null) {
            existing.importShared(content)
        } else {
            // The same ID for the same name, unless a definition renamed since holds it
            val id = WidgetDefinition.importedId(content.name)
                .takeIf { widgetDefinitionStorageService.findDefinition(it) == null }
                ?: UUID.randomUUID().toString()
            WidgetDefinition.imported(id = id, owner = accountId, content = content)
        }
        return widgetDefinitionStorageService.saveDefinition(imported)
    }

    override fun delete(id: String) {
        val definition = getDefinition(id)
        if (!canDelete(definition)) {
            throw AccessDeniedException("Not allowed to delete the widget definition $id")
        }
        if (definition.state == WidgetDefinitionState.PUBLISHED) {
            // A definition in use is not deleted. A draft is never in use: it is not placed on a dashboard.
            val count = dashboardStorageService.countDashboardsUsingWidgetDefinition(id)
            if (count > 0) {
                throw WidgetDefinitionInUseException(definition, count)
            }
            widgetDefinitionStorageService.findDraftOf(id)?.let {
                draftEnd(it)
                widgetDefinitionStorageService.deleteDefinition(it.id)
            }
        } else {
            draftEnd(definition)
        }
        widgetDefinitionStorageService.deleteDefinition(id)
    }

    @Transactional(readOnly = true)
    override fun getAuthorizations(definition: WidgetDefinition): WidgetDefinitionAuthorizations =
        if (currentAccountId == null) {
            WidgetDefinitionAuthorizations.NONE
        } else {
            WidgetDefinitionAuthorizations(
                edit = canEdit(definition),
                share = definition.state == WidgetDefinitionState.PUBLISHED &&
                        definition.scope == WidgetDefinitionScope.PRIVATE &&
                        definition.owner == currentAccountId &&
                        securityService.isGlobalFunctionGranted<DashboardSharing>(),
                delete = canDelete(definition),
            )
        }

    @Transactional(readOnly = true)
    override fun getOwner(definition: WidgetDefinition): WidgetDefinitionOwner? =
        // Reading an account is for who manages the accounts: only its name leaves this method
        securityService.asAdmin {
            try {
                accountService.getAccount(ID.of(definition.owner))
            } catch (_: AccountNotFoundException) {
                null
            }
        }?.let { WidgetDefinitionOwner(id = it.id(), fullName = it.fullName) }

    /**
     * The draft is published or deleted: the features attached to it let go of it.
     */
    private fun draftEnd(draft: WidgetDefinition) {
        draftListeners.orderedStream().forEach { it.onDraftEnd(draft) }
    }

    private fun requiredAccountId(): Int =
        currentAccountId ?: throw AccessDeniedException("An account is required to edit widget definitions.")

    /**
     * A draft and a private definition are edited by their owner. A shared definition is edited by
     * whoever can share.
     */
    private fun canEdit(definition: WidgetDefinition): Boolean =
        if (definition.state == WidgetDefinitionState.PUBLISHED && definition.scope == WidgetDefinitionScope.SHARED) {
            securityService.isGlobalFunctionGranted<DashboardSharing>()
        } else {
            definition.owner == currentAccountId && securityService.isGlobalFunctionGranted<DashboardEdition>()
        }

    private fun checkEdit(definition: WidgetDefinition) {
        if (!canEdit(definition)) {
            throw AccessDeniedException("Not allowed to edit the widget definition ${definition.id}")
        }
    }

    /**
     * A definition is deleted by its owner, and a shared one by whoever manages all dashboards.
     */
    private fun canDelete(definition: WidgetDefinition): Boolean {
        val own = definition.owner == currentAccountId && securityService.isGlobalFunctionGranted<DashboardEdition>()
        val shared = definition.state == WidgetDefinitionState.PUBLISHED &&
                definition.scope == WidgetDefinitionScope.SHARED
        return own || (shared && securityService.isGlobalFunctionGranted<DashboardGlobal>())
    }

    /**
     * The name of a published definition is unique among the published definitions its user can see.
     * Drafts are not named yet: a draft opened on a definition carries its name.
     */
    private fun checkName(definition: WidgetDefinition) {
        val taken = widgetDefinitionStorageService.findVisibleDefinitions(currentAccountId).any {
            it.state == WidgetDefinitionState.PUBLISHED && it.id != definition.id && it.name == definition.name
        }
        if (taken) {
            throw WidgetDefinitionNameAlreadyExistsException(definition.name)
        }
    }

}
