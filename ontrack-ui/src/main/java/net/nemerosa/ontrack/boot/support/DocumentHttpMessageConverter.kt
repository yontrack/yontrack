package net.nemerosa.ontrack.boot.support

import net.nemerosa.ontrack.common.Document
import org.apache.commons.io.IOUtils
import org.springframework.http.HttpInputMessage
import org.springframework.http.HttpOutputMessage
import org.springframework.http.MediaType
import org.springframework.http.converter.AbstractHttpMessageConverter

class DocumentHttpMessageConverter : AbstractHttpMessageConverter<Document>(
    MediaType.IMAGE_GIF,
    MediaType.IMAGE_JPEG,
    MediaType.IMAGE_PNG,
) {

    override fun supports(clazz: Class<*>): Boolean = Document::class.java.isAssignableFrom(clazz)

    override fun readInternal(clazz: Class<out Document>, inputMessage: HttpInputMessage): Document =
        Document(
            inputMessage.headers.contentType!!.toString(),
            IOUtils.toByteArray(inputMessage.body),
        )

    override fun writeInternal(document: Document, outputMessage: HttpOutputMessage) {
        outputMessage.headers.contentType = MediaType.parseMediaType(document.type)
        val content = document.content
        outputMessage.headers.contentLength = content.size.toLong()
        outputMessage.body.write(content)
    }
}
