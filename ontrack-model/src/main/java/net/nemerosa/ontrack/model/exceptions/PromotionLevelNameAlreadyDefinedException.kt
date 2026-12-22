package net.nemerosa.ontrack.model.exceptions

class PromotionLevelNameAlreadyDefinedException(name: String) :
    DuplicationException("Promotion level name already exists: $name")
