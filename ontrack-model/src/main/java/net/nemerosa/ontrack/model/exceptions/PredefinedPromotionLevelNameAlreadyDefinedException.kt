package net.nemerosa.ontrack.model.exceptions

class PredefinedPromotionLevelNameAlreadyDefinedException(name: String) :
    DuplicationException("Predefined promotion level name already exists: $name")
