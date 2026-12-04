package com.foodrescue.backend.file.service

import com.foodrescue.backend.account.repository.AccountRepository
import com.foodrescue.backend.common.exception.ApiException
import com.foodrescue.backend.file.repository.StoredFileRepository
import com.foodrescue.backend.file.storage.FileStorage
import com.foodrescue.backend.store.StoreStatus
import com.foodrescue.backend.store.repository.StoreRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import javax.imageio.ImageIO

@Service
class ProfileAvatarService(
    private val accounts: AccountRepository,
    private val stores: StoreRepository,
    private val files: StoredFileRepository,
    private val storage: FileStorage,
    private val jdbc: JdbcTemplate,
) {
    @Transactional
    fun changeAccount(actor: UUID, file: UUID?) {
        val account = accounts.findForUpdate(actor) ?: missing()
        if (file != null) prepareThumbnail(actor, file)
        account.avatarFileId = file
    }

    @Transactional
    fun changeStore(actor: UUID, storeId: UUID, file: UUID?) {
        val store = stores.findForUpdate(storeId) ?: missing()
        if (store.owner.id != actor || store.status !in setOf(StoreStatus.ACTIVE, StoreStatus.SUSPENDED)) missing()
        if (file != null) prepareThumbnail(actor, file)
        store.avatarFileId = file
    }

    @Transactional(readOnly = true)
    fun accountImage(actor: UUID, file: UUID) = thumbnail(
        "SELECT t.jpeg FROM avatar_thumbnail t JOIN account a ON a.avatar_file_id=t.file_id WHERE a.id=? AND t.file_id=?",
        actor, file
    )

    @Transactional(readOnly = true)
    fun storeImage(actor: UUID, storeId: UUID, file: UUID) = thumbnail(
        """SELECT t.jpeg FROM avatar_thumbnail t JOIN store s ON s.avatar_file_id=t.file_id
           WHERE s.id=? AND t.file_id=? AND (s.status='ACTIVE' OR s.owner_id=?)""",
        storeId, file, actor
    )

    private fun thumbnail(query: String, vararg params: UUID): ByteArray =
        jdbc.query(query, { rs, _ -> rs.getBytes("jpeg") }, *params).firstOrNull() ?: missing()

    // Only publish a re-encoded thumbnail. The original upload keeps its existing document access policy.
    private fun prepareThumbnail(actor: UUID, id: UUID) {
        val file = files.findById(id).orElse(null)?.takeIf { it.uploadedBy.id == actor } ?: missing()
        if (file.mimeType != "image/jpeg" || file.sizeBytes > 512 * 1024) invalid()
        val jpeg = storage.open(file.storageKey).use { input ->
            ImageIO.createImageInputStream(input).use { image ->
                val reader = ImageIO.getImageReadersByFormatName("JPEG").next()
                try {
                    reader.input = image
                    if (reader.getWidth(0) !in 1..512 || reader.getHeight(0) !in 1..512) invalid()
                    val decoded = reader.read(0) ?: invalid()
                    val copy = BufferedImage(decoded.width, decoded.height, BufferedImage.TYPE_INT_RGB)
                    val g = copy.createGraphics()
                    try { g.drawImage(decoded, 0, 0, null) } finally { g.dispose() }
                    ByteArrayOutputStream().use { output ->
                        ImageIO.write(copy, "jpeg", output)
                        output.toByteArray()
                    }
                } catch (_: IOException) { invalid() }
                finally { reader.dispose() }
            }
        }
        jdbc.update("INSERT INTO avatar_thumbnail(file_id,jpeg) VALUES (?,?) ON CONFLICT (file_id) DO NOTHING", id, jpeg)
    }

    private fun missing(): Nothing = throw ApiException(404, "NOT_FOUND", "Avatar not found")
    private fun invalid(): Nothing = throw ApiException(400, "INVALID_AVATAR", "Choose a JPEG thumbnail up to 512 x 512 pixels")
}
