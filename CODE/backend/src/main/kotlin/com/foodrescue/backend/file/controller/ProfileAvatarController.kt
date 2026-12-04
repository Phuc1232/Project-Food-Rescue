package com.foodrescue.backend.file.controller

import com.foodrescue.backend.common.security.CurrentAccount
import com.foodrescue.backend.file.service.ProfileAvatarService
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.util.UUID

data class AvatarSelection(val fileId: UUID)

@RestController
@RequestMapping("/api/v1")
class ProfileAvatarController(private val avatars: ProfileAvatarService, private val current: CurrentAccount) {
    @PutMapping("/accounts/me/avatar")
    fun setAccount(@RequestBody selection: AvatarSelection) = avatars.changeAccount(current.get().accountId, selection.fileId)

    @DeleteMapping("/accounts/me/avatar")
    fun clearAccount() = avatars.changeAccount(current.get().accountId, null)

    @PutMapping("/stores/{storeId}/avatar")
    fun setStore(@PathVariable storeId: UUID, @RequestBody selection: AvatarSelection) =
        avatars.changeStore(current.get().accountId, storeId, selection.fileId)

    @DeleteMapping("/stores/{storeId}/avatar")
    fun clearStore(@PathVariable storeId: UUID) = avatars.changeStore(current.get().accountId, storeId, null)

    @GetMapping("/accounts/me/avatar/{fileId}")
    fun account(@PathVariable fileId: UUID) = image(avatars.accountImage(current.get().accountId, fileId))

    @GetMapping("/stores/{storeId}/avatar/{fileId}")
    fun store(@PathVariable storeId: UUID, @PathVariable fileId: UUID) = image(avatars.storeImage(current.get().accountId, storeId, fileId))

    private fun image(bytes: ByteArray) = ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore()).body(bytes)
}
