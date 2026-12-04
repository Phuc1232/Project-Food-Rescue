package com.foodrescue.backend

import com.foodrescue.backend.support.StoreTestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class ProfileAvatarTests : StoreTestFixtures() {
    private fun uploadAvatar(token: String): String {
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB)
        val bytes = ByteArrayOutputStream().use { output ->
            check(ImageIO.write(image, "jpeg", output))
            output.toByteArray()
        }
        val response = upload(bytes, token, "avatar.jpg", "image/jpeg")
        assertEquals(201, response.statusCode())
        return json(response)["id"].asString()
    }

    @Test fun `customer can set replace and clear a private avatar`() {
        val token = user("avatar-customer@example.test")
        val other = user("other-customer@example.test")
        val profilePath = "/api/v1/accounts/me"
        val path = "$profilePath/avatar"
        val initial = json(call(profilePath, token = token))
        assertTrue(initial["avatarSupported"].asBoolean())
        val first = uploadAvatar(token)
        assertEquals(404, call(path, "PUT", mapOf("fileId" to first), other).statusCode())
        assertEquals(400, call(path, "PUT", mapOf("fileId" to fileId(token)), token).statusCode())
        var previous: String? = null
        for (id in listOf(first, uploadAvatar(token))) {
            assertTrue(call(path, "PUT", mapOf("fileId" to id), token).statusCode() in 200..204)
            assertEquals(id, json(call(profilePath, token = token))["avatarFileId"].asString())
            val thumbnail = download("$path/$id", token)
            assertEquals(200, thumbnail.statusCode())
            assertEquals(32, ImageIO.read(thumbnail.body().inputStream()).width)
            assertEquals(404, download("$path/$id", other).statusCode())
            previous?.let { assertEquals(404, download("$path/$it", token).statusCode()) }
            previous = id
        }
        assertTrue(call(path, "DELETE", token = token).statusCode() in 200..204)
        assertEquals(404, download("$path/$previous", token).statusCode())
        assertFalse(json(call(profilePath, token = token)).path("avatarFileId").isString)
    }

    @Test fun `only owner changes the store logo and its visibility follows the store`() {
        val owner = user("owner@example.test")
        val admin = makeAdmin("admin@example.test")
        val customer = user("buyer@example.test")
        val storeId = store(owner, admin)
        val path = "/api/v1/stores/$storeId/avatar"
        val logo = uploadAvatar(owner)
        assertTrue(json(profile(storeId, owner))["avatarSupported"].asBoolean())
        assertEquals(404, call(path, "PUT", mapOf("fileId" to logo), customer).statusCode())
        assertTrue(call(path, "PUT", mapOf("fileId" to logo), owner).statusCode() in 200..204)
        assertEquals(logo, json(profile(storeId, owner))["avatarFileId"].asString())
        assertFalse(json(call("/api/v1/accounts/me", token = owner)).path("avatarFileId").isString)
        assertEquals(200, download("$path/$logo", customer).statusCode())
        assertEquals(200, setStatus(storeId, admin, "SUSPEND").statusCode())
        assertEquals(404, download("$path/$logo", customer).statusCode())
        assertEquals(200, download("$path/$logo", owner).statusCode())
        assertTrue(call(path, "DELETE", token = owner).statusCode() in 200..204)
        assertEquals(404, download("$path/$logo", owner).statusCode())
    }
}
