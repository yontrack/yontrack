package net.nemerosa.ontrack.model.buildfilter

interface StandardFilterProviderDataBuilder : StandardFilterDataBuilder<StandardFilterProviderDataBuilder> {

    fun build(): BuildFilterProviderData<*>

}
