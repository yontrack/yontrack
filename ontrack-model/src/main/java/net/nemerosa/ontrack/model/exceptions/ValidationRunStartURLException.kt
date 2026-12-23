package net.nemerosa.ontrack.model.exceptions

/**
 * The link to the pipeline run given with the start of a validation (#2291) is refused: not an HTTP(S) URL,
 * or too long.
 */
class ValidationRunStartURLException(url: String, reason: String) :
    InputException("The link to the pipeline run is refused ($reason): ${url.take(100)}")
