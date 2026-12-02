package com.foodrescue.app.feature.store.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.network.ApiException
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.geography.HcmWards
import com.foodrescue.geography.WardPinStatus
import com.foodrescue.geography.WardPinResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class StoreManagementViewModel(
    private val savedState: SavedStateHandle,
    private val repository: OwnerStoreRepository,
    banks: List<PayoutBank> = emptyList(),
    requiresDocuments: Boolean = false,
) : ViewModel() {
    var state by mutableStateOf(StoreManagementState(banks = banks, requiresDocuments = requiresDocuments))
        private set
    private var pinJob: Job? = null
    private val registering get() = state.store?.status in setOf(StoreReviewStatus.DRAFT, StoreReviewStatus.CHANGES_REQUIRED)

    fun retryPin() = checkDraftPin(force = true)

    private fun checkDraftPin(force: Boolean = false) {
        val point = state.draft.location
        val ward = HcmWards.find(state.draft.area, state.draft.district)
        val pending = if (registering && point != null && ward != null) WardPinCheck(ward, point) else null
        if (!force && state.pinCheck?.copy(result = null) == pending) return
        pinJob?.cancel()
        state = state.copy(pinCheck = pending)
        if (pending == null) return
        pinJob = viewModelScope.launch {
            delay(250)
            val result = try { repository.checkPin(pending.ward.code, pending.point) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { WardPinResult(WardPinStatus.UNKNOWN) }
            ensureActive()
            if (state.pinCheck == pending) state = state.copy(pinCheck = pending.copy(result = result))
        }
    }

    fun load(force: Boolean = false) {
        if ((!force && !state.loading) || state.busy) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val store = repository.load()
                val form = savedState.get<ArrayList<String>>("store.form")?.takeIf { it.size in listOf(9, 11, 12, 13) }
                val draft = form?.let {
                    val point = if (it.size == 9) store.profile.location else runCatching {
                        GeoPoint(it[9].toDouble(), it[10].toDouble())
                    }.getOrNull()
                    OwnerStoreProfile(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8], point, it.getOrNull(11) ?: store.profile.contactEmail, it.getOrNull(12) ?: store.profile.district)
                }
                    ?: store.profile
                val bank = savedState.get<ArrayList<String>>("store.bank")?.takeIf { it.size == 3 }
                val documents = repository.documentDraft?.entries.orEmpty()
                state = state.copy(store = store, draft = draft,
                    documents = documents.mapValues { it.value.uri }, uploaded = documents.filterValues { it.fileId != null }.keys,
                    payoutDraft = bank?.let { (name, holder, number) ->
                        StorePayoutAccount(name, holder, number.takeIf { value -> value.all { it in '0'..'9' } }.orEmpty())
                    } ?: store.payout.editableDraft(),
                    step = (savedState.get<Int>("store.step") ?: 0).coerceIn(0, 2),
                    accepted = savedState["store.accepted"] ?: false, loading = false, busy = false,
                    pinConfirmed = savedState["store.pinConfirmed"] ?: (draft.location != null))
                checkDraftPin()
            } catch (error: CancellationException) { throw error
            } catch (_: Exception) { state = state.copy(busy = false, error = "Không tải được thông tin cửa hàng. Vui lòng thử lại.") }
        }
    }

    fun beginProfileEdit() {
        if (state.busy) return
        state = state.copy(draft = state.store?.profile ?: OwnerStoreProfile(), errors = emptySet(), error = null,
            pinConfirmed = state.store?.profile?.location != null)
        checkDraftPin()
        rememberDraft()
    }

    fun beginPayoutEdit() {
        if (state.busy) return
        state = state.copy(payoutDraft = state.store?.payout.editableDraft(), payoutErrors = emptySet(), error = null)
        rememberPayout()
    }

    fun edit(field: StoreField, input: String) {
        if (state.busy) return
        val value = input.take(when (field) { StoreField.DESCRIPTION -> 500; StoreField.EMAIL -> 254; else -> 180 })
        val draft = state.draft
        state = state.copy(draft = when (field) {
            StoreField.NAME -> draft.copy(name = value)
            StoreField.CATEGORY -> draft.copy(category = value)
            StoreField.CONTACT -> draft.copy(contactName = value)
            StoreField.PHONE -> draft.copy(phone = value.take(13))
            StoreField.ADDRESS -> draft.copy(address = value, location = draft.location.takeIf { registering || value.trim() == draft.address.trim() })
            StoreField.DISTRICT -> draft.copy(district = value,
                area = draft.area.takeIf { HcmWards.find(it, value) != null || value == draft.district }.orEmpty(), location = draft.location.takeIf { registering || value == draft.district })
            StoreField.AREA -> draft.copy(area = value, location = draft.location.takeIf { registering || value.trim() == draft.area.trim() })
            StoreField.DESCRIPTION -> draft.copy(description = value)
            StoreField.OPEN -> draft.copy(opensAt = value.take(5))
            StoreField.CLOSE -> draft.copy(closesAt = value.take(5))
            StoreField.LOCATION -> draft
            StoreField.EMAIL -> draft.copy(contactEmail = value)
        }, errors = state.errors - field, error = null)
        if (field == StoreField.AREA || field == StoreField.DISTRICT) checkDraftPin()
        rememberDraft()
    }

    fun previewLocation(point: GeoPoint) {
        if (!registering || state.draft.location == point) return
        state = state.copy(draft = state.draft.copy(location = point), pinConfirmed = false, error = null)
        rememberDraft()
        checkDraftPin()
    }

    fun selectLocation(point: GeoPoint) {
        if (state.busy || point.latitude !in -85.0..85.0) return
        state = state.copy(draft = state.draft.copy(location = point), pinConfirmed = true,
            errors = state.errors - StoreField.LOCATION, error = null)
        rememberDraft()
        checkDraftPin()
    }

    fun editPayout(field: PayoutField, input: String) {
        if (state.busy) return
        val value = input.take(100)
        state = state.copy(payoutDraft = when (field) {
            PayoutField.BANK -> state.payoutDraft.copy(bank = value)
            PayoutField.HOLDER -> state.payoutDraft.copy(holder = value)
            PayoutField.NUMBER -> state.payoutDraft.copy(number = value.filter { it in '0'..'9' }.take(19))
        }, payoutErrors = state.payoutErrors - field, error = null)
        rememberPayout()
    }

    fun accept(value: Boolean) {
        state = state.copy(accepted = value, acceptanceError = false)
        savedState["store.accepted"] = value
    }

    fun previousStep() { if (!state.busy) setStep((state.step - 1).coerceAtLeast(0)) }
    fun editRegistrationAddress() { if (!state.busy) setStep(1) }
    fun nextStep() {
        if (state.busy) return
        val relevant = if (state.step == 0) setOf(StoreField.NAME, StoreField.CATEGORY, StoreField.DESCRIPTION)
            else StoreField.entries.toSet() - setOf(StoreField.NAME, StoreField.CATEGORY, StoreField.DESCRIPTION)
        val errors = registrationErrors().intersect(relevant)
        state = state.copy(errors = errors)
        if (errors.isEmpty()) setStep((state.step + 1).coerceAtMost(2))
    }
    private fun setStep(step: Int) { state = state.copy(step = step); savedState["store.step"] = step }

    fun saveDraft() = perform(StoreSaved.DRAFT) {
        val local = repository.saveDraft(state.draft)
        state.store?.copy(profile = local.profile) ?: local
    }
    private fun registrationErrors() = buildSet {
        addAll(state.draft.validationErrors())
        if (HcmWards.find(state.draft.area, state.draft.district) == null) add(StoreField.AREA)
        if (!state.pinConfirmed || state.pinCheck?.result?.status != WardPinStatus.MATCH) add(StoreField.LOCATION)
    }

    fun submit() {
        val errors = registrationErrors()
        state = state.copy(errors = errors, acceptanceError = errors.isEmpty() && !state.accepted)
        if (errors.isNotEmpty()) { setStep(if (StoreField.NAME in errors || StoreField.CATEGORY in errors) 0 else 1); return }
        if (!state.accepted) return
        if (state.requiresDocuments && !state.documents.keys.containsAll(requiredStoreDocuments.keys)) {
            state = state.copy(error = "Vui lòng đính kèm đủ giấy tờ: " + requiredStoreDocuments.filterKeys { it !in state.documents }.values.joinToString(", ") + "."); return
        }
        perform(StoreSaved.APPLICATION) { repository.submit(state.draft, state.documents) }
    }
    fun attachDocument(type: String, uri: String) {
        if (state.busy || type !in requiredStoreDocuments) return
        repository.documentDraft?.select(type, uri)
        state = state.copy(documents = state.documents + (type to uri), uploaded = state.uploaded - type,
            documentErrors = state.documentErrors - type, error = null)
    }
    fun saveProfile() {
        val errors = state.draft.validationErrors()
        state = state.copy(errors = errors)
        if (errors.isEmpty()) perform(StoreSaved.PROFILE) { repository.updateProfile(state.draft) }
    }
    fun cancelProfileChange(id: String) = perform(StoreSaved.CHANGE_CANCELLED) { repository.cancelProfileChange(id) }
    private fun validatePayout(): Boolean {
        val errors = state.payoutDraft.validationErrors(state.banks)
        state = state.copy(payoutErrors = errors)
        return errors.isEmpty()
    }
    fun savePayout() {
        if (validatePayout()) perform(StoreSaved.PAYOUT) { repository.updatePayout(state.payoutDraft) }
    }
    fun consumeSaved() { state = state.copy(saved = null) }
    fun clearTransient() {
        state = state.copy(draft = state.store?.profile ?: OwnerStoreProfile(),
            pinConfirmed = state.store?.profile?.location != null,
            payoutDraft = state.store?.payout.editableDraft(), step = 0, accepted = false, acceptanceError = false,
            errors = emptySet(), payoutErrors = emptySet(), error = null, saved = null)
        savedState.remove<ArrayList<String>>("store.form")
        savedState.remove<ArrayList<String>>("store.bank")
        savedState.remove<Int>("store.step")
        savedState.remove<Boolean>("store.accepted")
        savedState.remove<Boolean>("store.pinConfirmed")
        checkDraftPin()
    }
    private fun submissionFailure(error: Throwable, uploadType: String? = null) {
        val api = (error as? ApiException)?.error
        val fields = (api as? ApiError.Validation)?.fields.orEmpty()
        val invalid = fields.mapNotNull { violation ->
            when (violation.field.substringBefore('[').substringBefore('.')) {
                "storeName" -> StoreField.NAME
                "businessDescription" -> StoreField.DESCRIPTION
                "latitude", "longitude", "location" -> StoreField.LOCATION
                "address" -> StoreField.ADDRESS
                "wardCode" -> StoreField.AREA
                "legacyDistrict" -> StoreField.DISTRICT
                "contactPhone" -> StoreField.PHONE
                "openingHours" -> if (violation.field.endsWith("opensAt")) StoreField.OPEN else StoreField.CLOSE
                else -> null
            }
        }.toSet()
        val documentTypes = state.documents.keys.toList()
        val badDocs = fields.filter { it.field.startsWith("documents") }.flatMap { violation ->
            val index = violation.field.substringAfter('[', "").substringBefore(']').toIntOrNull()
            index?.let { documentTypes.getOrNull(it) }?.let(::listOf) ?: documentTypes
        }.toSet() + listOfNotNull(uploadType.takeIf { api == null || api is ApiError.Validation })
        val message = when {
            fields.any { it.field == "location" } -> fields.first { it.field == "location" }.message
            api is ApiError.RateLimited -> api.userMessage()
            uploadType != null && (api == null || api is ApiError.Validation) ->
                "Kiểm tra " + requiredStoreDocuments[uploadType] + ". Chọn tệp JPEG, PNG, WebP hoặc PDF đọc được, tối đa 10 MB."
            invalid.isNotEmpty() -> "Cần kiểm tra lại " + invalid.joinToString(", ") { it.label.lowercase() } + "."
            badDocs.isNotEmpty() && api is ApiError.Validation -> "Kiểm tra giấy tờ được đánh dấu rồi gửi lại."
            else -> api?.userMessage() ?: "Chưa gửi được hồ sơ. Vui lòng thử lại."
        }
        val step = when {
            invalid.any { it in setOf(StoreField.NAME, StoreField.DESCRIPTION) } -> 0
            invalid.isNotEmpty() -> 1
            else -> 2
        }
        state = state.copy(busy = false, errors = invalid, documentErrors = badDocs, error = message,
            uploaded = repository.documentDraft?.entries.orEmpty().filterValues { it.fileId != null }.keys)
        setStep(step)
        if (StoreField.LOCATION in invalid) retryPin()
    }

    private fun perform(kind: StoreSaved, action: suspend () -> OwnerStore) {
        if (state.busy || state.store == null) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val store = action()
                state = state.copy(store = store, busy = false, saved = kind)
                if (kind == StoreSaved.PAYOUT) state = state.copy(payoutDraft = store.payout.editableDraft())
                if (kind == StoreSaved.APPLICATION) state = state.copy(documents = emptyMap(), uploaded = emptySet(), documentErrors = emptySet())
                if (kind != StoreSaved.DRAFT) {
                    savedState.remove<ArrayList<String>>("store.form")
                    savedState.remove<ArrayList<String>>("store.bank")
                    savedState.remove<Int>("store.step")
                    savedState.remove<Boolean>("store.accepted")
                    savedState.remove<Boolean>("store.pinConfirmed")
                }
            } catch (error: CancellationException) { throw error
            } catch (failure: ApplicationUploadFailure) {
                submissionFailure(failure.cause ?: failure, failure.type)
            } catch (failure: ApiException) {
                if (kind == StoreSaved.APPLICATION) submissionFailure(failure)
                else state = state.copy(busy = false, error = failure.error.userMessage())
            } catch (_: PendingStoreProfileChange) { state = state.copy(busy = false,
                error = "Đã có yêu cầu đổi thông tin đang chờ duyệt. Xem hoặc hủy yêu cầu đó trước khi gửi thay đổi mới.")
            } catch (_: Exception) { state = state.copy(busy = false, error = "Chưa lưu được thông tin. Nội dung của bạn vẫn được giữ lại, vui lòng thử lại.") }
        }
    }
    private fun rememberDraft() {
        savedState["store.pinConfirmed"] = state.pinConfirmed
        val d = state.draft
        savedState["store.form"] = arrayListOf(d.name, d.category, d.contactName, d.phone, d.address, d.area, d.description,
            d.opensAt, d.closesAt, d.location?.latitude?.toString().orEmpty(), d.location?.longitude?.toString().orEmpty(), d.contactEmail, d.district)
    }
    private fun rememberPayout() {
        val d = state.payoutDraft
        savedState["store.bank"] = arrayListOf(d.bank, d.holder, d.number)
    }
}
