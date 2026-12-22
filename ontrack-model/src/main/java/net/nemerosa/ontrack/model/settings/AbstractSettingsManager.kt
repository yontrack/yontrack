package net.nemerosa.ontrack.model.settings

import net.nemerosa.ontrack.model.security.GlobalSettings
import net.nemerosa.ontrack.model.security.SecurityService

abstract class AbstractSettingsManager<T : Any> protected constructor(
    final override val settingsClass: Class<T>,
    private val cachedSettingsService: CachedSettingsService,
    private val securityService: SecurityService,
) : SettingsManager<T> {

    final override val settings: T
        get() {
            checkRead()
            return cachedSettingsService.getCachedSettings(settingsClass)
        }

    /**
     * Checks that the current user may read these settings: only the administrators may.
     *
     * A settings manager overrides it only for settings which decide no permission and hold
     * nothing secret, to open their reading to more users. Saving the settings always requires
     * the [GlobalSettings] function.
     */
    protected open fun checkRead() {
        securityService.checkGlobalFunction(GlobalSettings::class.java)
    }

    final override fun saveSettings(settings: T) {
        securityService.checkGlobalFunction(GlobalSettings::class.java)
        cachedSettingsService.invalidate(settingsClass)
        doSaveSettings(settings)
        // Outside of a transaction, a read by another thread during the writing would have put
        // the previous settings back into the cache
        cachedSettingsService.invalidate(settingsClass)
    }

    protected abstract fun doSaveSettings(settings: T)

}
