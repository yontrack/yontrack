package net.nemerosa.ontrack.model.exceptions

class ImageTypeNotAcceptedException(type: String, vararg imageTypes: String) :
    InputException("The image type '$type' is not accepted. It should be one of: ${imageTypes.joinToString(",")}")
