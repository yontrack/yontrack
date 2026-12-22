package net.nemerosa.ontrack.model.exceptions

class ImageFileSizeException(size: Long, maxSize: Long) :
    InputException("Image size (${size / 1024} K) is too big. It should be at most ${maxSize / 1024} K")
