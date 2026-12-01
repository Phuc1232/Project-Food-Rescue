package com.foodrescue.app.di

import com.foodrescue.app.feature.store.presentation.StoreApplicationsViewModel
import com.foodrescue.app.feature.store.data.LocalStoreApplicationRepository
import android.content.Context
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.foodrescue.app.core.util.AndroidLocationSource
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.discovery.domain.CatalogRepository
import com.foodrescue.app.core.common.LocationSource
import com.foodrescue.app.feature.discovery.presentation.DiscoveryViewModel
import com.foodrescue.app.feature.order.presentation.BookingViewModel
import com.foodrescue.app.feature.order.data.LocalOrderHistoryStore
import com.foodrescue.app.feature.order.data.LocalOrderLedger
import com.foodrescue.app.feature.order.data.SharedOrderHistoryStore
import com.foodrescue.app.feature.order.data.LocalOwnerOrderRepository
import com.foodrescue.app.feature.order.presentation.OwnerOrdersViewModel
import com.foodrescue.app.feature.surprisebox.data.LocalSaleCatalogRepository
import com.foodrescue.app.feature.payment.data.LocalPaymentRepository
import com.foodrescue.app.feature.refund.data.LocalRefundRepository
import com.foodrescue.app.feature.complaint.data.LocalComplaintRepository
import com.foodrescue.app.feature.complaint.data.LocalEvidenceStore
import com.foodrescue.app.feature.complaint.presentation.ComplaintViewModel
import com.foodrescue.app.feature.store.data.LocalOwnerStoreRepository
import com.foodrescue.app.feature.store.data.LocalPartnerProfileDrafts
import com.foodrescue.app.feature.store.data.LocalPublicStoreRepository
import com.foodrescue.app.feature.store.data.LocalPayoutBanks
import com.foodrescue.app.feature.store.presentation.StoreManagementViewModel
import com.foodrescue.app.feature.menu.data.LocalMenuAssetStore
import com.foodrescue.app.feature.menu.data.LocalMenuRepository
import com.foodrescue.app.feature.menu.presentation.MenuViewModel
import com.foodrescue.app.feature.surprisebox.data.LocalOwnerBoxRepository
import com.foodrescue.app.feature.surprisebox.presentation.OwnerBoxesViewModel
import com.foodrescue.app.feature.staff.data.LocalEmployeeDirectory
import com.foodrescue.app.feature.staff.data.LocalEmployeeRepository
import com.foodrescue.app.feature.staff.domain.StaffAccessRepository
import com.foodrescue.app.feature.staff.presentation.EmployeeViewModel
import com.foodrescue.app.feature.staff.presentation.StaffAccessViewModel
import com.foodrescue.app.feature.staff.presentation.StaffPackingViewModel
import com.foodrescue.app.feature.staff.data.LocalStaffPackingRepository
import com.foodrescue.app.feature.staff.data.LocalStaffHandoverRepository
import com.foodrescue.app.feature.staff.presentation.StaffHandoverViewModel
import com.foodrescue.app.feature.staff.presentation.StaffBoxConditionViewModel
import com.foodrescue.app.feature.staff.presentation.StaffNoShowViewModel
import com.foodrescue.app.feature.staff.data.LocalStaffNoShowRepository
import com.foodrescue.app.feature.staff.data.LocalStaffBoxConditionRepository
import com.foodrescue.app.feature.complaint.data.LocalComplaintHolds
import com.foodrescue.app.feature.finance.data.LocalRevenueRepository
import com.foodrescue.app.feature.finance.data.LocalSettlementStore
import com.foodrescue.app.feature.finance.presentation.RevenueViewModel

/** Composition root: Remote* repositories when [NetworkModule.useRemoteApi], otherwise the offline Local* demo. */
object RepositoryModule {
    internal fun notificationsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.notification.presentation.NotificationsViewModel(
            if (NetworkModule.useRemoteApi) com.foodrescue.app.feature.notification.data.remote.RemoteNotificationRepository(NetworkModule.api()) else null) }
    }

    internal fun authRepository(): com.foodrescue.app.feature.auth.domain.AuthRepository =
        com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository(NetworkModule.api(), NetworkModule.api(), NetworkModule.tokenStore)

    /** Server session of the signed-in account (set by AppNavHost in remote mode); store adapters read it. */
    @Volatile internal var remoteSession: com.foodrescue.app.feature.auth.domain.AccountSession? = null
    private val storeOps by lazy { NetworkModule.api<com.foodrescue.app.feature.staff.data.remote.StoreOpsApi>() }
    private val ownerApi by lazy { NetworkModule.api<com.foodrescue.app.feature.store.data.remote.OwnerApi>() }
    private val ownerContext by lazy { com.foodrescue.app.feature.store.data.remote.OwnerContext(ownerApi) { remoteSession } }
    private fun uploader(context: Context) = com.foodrescue.app.core.network.FileUploader(context, NetworkModule.api())
    private val adminApi by lazy { NetworkModule.api<com.foodrescue.app.feature.account.data.remote.AdminApi>() }
    private val ownerOperationsContext by lazy { com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext(storeOps, ownerOperations = true) { remoteSession } }
    private val staffContext by lazy { com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext(storeOps) { remoteSession } }

    internal fun financeStatisticsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.finance.presentation.FinanceStatisticsViewModel(
            com.foodrescue.app.feature.account.data.remote.RemoteFinanceStatisticsRepository(adminApi)) }
    }
    internal fun adminPaymentsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.finance.presentation.AdminPaymentsViewModel(
            com.foodrescue.app.feature.account.data.remote.RemoteAdminPaymentRepository(adminApi)) }
    }
    internal fun ownerFinanceDetailsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.finance.presentation.OwnerFinanceDetailsViewModel(
            com.foodrescue.app.feature.store.data.remote.RemoteOwnerFinanceDetailsRepository(ownerApi, ownerContext)) }
    }
    internal fun storeEntitlementsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.finance.presentation.StoreEntitlementsViewModel(
            com.foodrescue.app.feature.store.data.remote.RemoteStoreEntitlementRepository(ownerApi, ownerContext)) }
    }
    internal fun changePasswordViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.auth.presentation.ChangePasswordViewModel(authRepository()) }
    }

    /** Remote only: admin queues of cancellation requests and store change requests. */
    internal fun adminCancellationsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.order.presentation.AdminCancellationsViewModel(
            com.foodrescue.app.feature.account.data.remote.RemoteAdminCancellationRepository(adminApi)) }
    }
    internal fun storeChangeReviewViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.store.presentation.StoreChangeReviewViewModel(
            com.foodrescue.app.feature.account.data.remote.RemoteStoreChangeReviewRepository(adminApi)) }
    }

    /** Remote only: pending staff invitations of the signed-in account (null in the offline demo). */
    internal fun staffInvitationsViewModelFactory() = viewModelFactory {
        initializer { com.foodrescue.app.feature.staff.presentation.StaffInvitationsViewModel(
            com.foodrescue.app.feature.staff.data.remote.RemoteStaffInvitationRepository(storeOps)) }
    }

    internal val authViewModelFactory = viewModelFactory {
        initializer {
            com.foodrescue.app.feature.auth.presentation.AuthViewModel(if (NetworkModule.useRemoteApi) authRepository() else null)
        }
    }

    internal fun adminFinanceViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer com.foodrescue.app.feature.finance.presentation.AdminFinanceViewModel(createSavedStateHandle(), com.foodrescue.app.feature.account.data.remote.RemoteAdminSettlementRepository(adminApi, uploader(checkNotNull(this[APPLICATION_KEY]))))
            com.foodrescue.app.feature.finance.presentation.AdminFinanceViewModel(createSavedStateHandle(),
            com.foodrescue.app.feature.finance.data.LocalAdminSettlementRepository(checkNotNull(this[APPLICATION_KEY]), email)) }
    }
    internal fun financialPolicyViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer com.foodrescue.app.feature.finance.presentation.FinancialPolicyViewModel(com.foodrescue.app.feature.account.data.remote.RemoteFinancialPolicyRepository(adminApi))
            com.foodrescue.app.feature.finance.presentation.FinancialPolicyViewModel(
            com.foodrescue.app.feature.finance.data.LocalFinancialPolicyRepository(checkNotNull(this[APPLICATION_KEY]), email)) }
    }
    internal val accountAccessViewModelFactory = viewModelFactory {
        initializer { com.foodrescue.app.feature.account.presentation.AccountAccessViewModel(
            accountSessionRepository(checkNotNull(this[APPLICATION_KEY]))) }
    }
    internal fun accountSessionRepository(context: Context): com.foodrescue.app.feature.account.domain.AccountSessionRepository =
        com.foodrescue.app.feature.account.data.LocalAccountSessionRepository(context)

    internal fun adminUsersViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer com.foodrescue.app.feature.account.presentation.AdminUsersViewModel(createSavedStateHandle(), com.foodrescue.app.feature.account.data.remote.RemoteAccountManagementRepository(adminApi))
           
            com.foodrescue.app.feature.account.presentation.AdminUsersViewModel(createSavedStateHandle(),
                com.foodrescue.app.feature.account.data.LocalAccountManagementRepository(checkNotNull(this[APPLICATION_KEY]), email))
        }
    }
    internal fun storeSupervisionViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer com.foodrescue.app.feature.store.presentation.StoreSupervisionViewModel(createSavedStateHandle(), com.foodrescue.app.feature.account.data.remote.RemoteStoreSupervisionRepository(adminApi, storeOps))
           
            com.foodrescue.app.feature.store.presentation.StoreSupervisionViewModel(createSavedStateHandle(),
                com.foodrescue.app.feature.store.data.LocalStoreSupervisionRepository(checkNotNull(this[APPLICATION_KEY]), email))
        }
    }
    internal fun adminRefundsViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer com.foodrescue.app.feature.refund.presentation.AdminRefundsViewModel(createSavedStateHandle(), com.foodrescue.app.feature.account.data.remote.RemoteAdminRefundRepository(adminApi, uploader(checkNotNull(this[APPLICATION_KEY]))))
           
            val context = checkNotNull(this[APPLICATION_KEY])
            com.foodrescue.app.feature.refund.presentation.AdminRefundsViewModel(createSavedStateHandle(),
                com.foodrescue.app.feature.refund.data.LocalAdminRefundRepository(context, email,
                    com.foodrescue.app.feature.refund.data.LocalRefundProcessor(context)))
        }
    }
    internal fun adminComplaintsViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer com.foodrescue.app.feature.complaint.presentation.AdminComplaintsViewModel(createSavedStateHandle(), com.foodrescue.app.feature.account.data.remote.RemoteComplaintReviewRepository(adminApi, remoteOrders))
           
            com.foodrescue.app.feature.complaint.presentation.AdminComplaintsViewModel(createSavedStateHandle(),
                com.foodrescue.app.feature.complaint.data.LocalComplaintReviewRepository(checkNotNull(this[APPLICATION_KEY]), email))
        }
    }
    private const val AUTO_APPROVE_STORE_APPLICATIONS = false
    // Owner revenue policy confirmed by the product owner: 20%, rounded per order.
    private const val OWNER_COMMISSION_BPS = 2000
    /** One shared server catalogue per process (discovery + booking + policy terms). */
    internal val remoteCatalog by lazy {
        com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository(NetworkModule.api())
    }
    private val remoteOrders by lazy {
        com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway(NetworkModule.api(), remoteCatalog, NetworkModule.fileUploader)
    }

    private fun catalogRepository(context: Context): CatalogRepository {
        if (NetworkModule.useRemoteApi) return remoteCatalog
        val directory = LocalPublicStoreRepository(context)
        val published = LocalSaleCatalogRepository(context, directory::readStores, LocalOrderLedger(context))
        val fixtures = LocalCatalogRepository()
        return object : CatalogRepository {
            override fun getBoxes() = fixtures.getBoxes() + published.getBoxes()
        }
    }

    internal val discoveryViewModelFactory = viewModelFactory {
        initializer { DiscoveryViewModel(createSavedStateHandle(), catalogRepository(checkNotNull(this[APPLICATION_KEY])),
            if (NetworkModule.useRemoteApi) remoteCatalog else LocalPublicStoreRepository(checkNotNull(this[APPLICATION_KEY]))) }
    }

    internal fun bookingViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            val catalog = catalogRepository(context)
            if (NetworkModule.useRemoteApi) return@initializer BookingViewModel(createSavedStateHandle(), catalog,
                { com.foodrescue.app.feature.payment.domain.PaymentResult.UNAVAILABLE }, history = null,
                policies = remoteCatalog, remote = remoteOrders)
            BookingViewModel(createSavedStateHandle(), catalog,
                LocalPaymentRepository(context), SharedOrderHistoryStore(email, LocalOrderLedger(context),
                    LocalOrderHistoryStore(context, email), catalog), LocalRefundRepository(context),
                policies = com.foodrescue.app.feature.finance.data.LocalFinancialPolicyStore(context))
        }
    }

    internal fun complaintViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer checkNotNull(this[APPLICATION_KEY]).let { context -> val evidence = LocalEvidenceStore(context, email)
                ComplaintViewModel(com.foodrescue.app.feature.complaint.data.remote.RemoteComplaintRepository(NetworkModule.api(), NetworkModule.api(), uploader(context),
                    LocalComplaintRepository(context, email, evidence)), evidence, banks = LocalPayoutBanks.all) }
           
            val context = checkNotNull(this[APPLICATION_KEY])
            val evidence = LocalEvidenceStore(context, email)
            ComplaintViewModel(LocalComplaintRepository(context, email, evidence), evidence, banks = LocalPayoutBanks.all)
        }
    }

    internal fun locationSource(context: Context): LocationSource =
        AndroidLocationSource(context.applicationContext)

    internal fun isStoreOwner(context: Context, email: String): Boolean =
        if (NetworkModule.useRemoteApi) remoteSession?.ownedStore != null else LocalOwnerStoreRepository(context, email).hasApplication()

    internal fun storeViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            if (NetworkModule.useRemoteApi) return@initializer StoreManagementViewModel(createSavedStateHandle(), com.foodrescue.app.feature.store.data.remote.RemoteOwnerStoreRepository(ownerApi, ownerContext, uploader(context),
                LocalPartnerProfileDrafts(context, email), com.foodrescue.app.feature.store.data.partnerDocumentDraft(context, email)), LocalPayoutBanks.all, requiresDocuments = true)
            StoreManagementViewModel(createSavedStateHandle(), LocalOwnerStoreRepository(context, email,
                autoApproveSubmittedApplications = AUTO_APPROVE_STORE_APPLICATIONS), LocalPayoutBanks.all)
        }
    }

    internal fun menuViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            val assets = LocalMenuAssetStore(context, email)
            if (NetworkModule.useRemoteApi) return@initializer MenuViewModel(createSavedStateHandle(),
                com.foodrescue.app.feature.store.data.remote.RemoteMenuRepository(ownerApi, storeOps, ownerContext, uploader(context)), assets)
            MenuViewModel(createSavedStateHandle(),
                LocalMenuRepository(context, email, LocalOwnerStoreRepository(context, email), assets), assets)
        }
    }

    internal fun ownerBoxesViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            val owner = LocalOwnerStoreRepository(context, email)
            if (NetworkModule.useRemoteApi) return@initializer OwnerBoxesViewModel(createSavedStateHandle(), com.foodrescue.app.feature.store.data.remote.RemoteOwnerBoxRepository(ownerApi, storeOps, ownerContext, uploader(context)),
                com.foodrescue.app.feature.store.data.remote.RemoteMenuRepository(ownerApi, storeOps, ownerContext, uploader(context)))
            OwnerBoxesViewModel(createSavedStateHandle(), LocalOwnerBoxRepository(context, email, owner, LocalOrderLedger(context),
                LocalPublicStoreRepository(context).register(LocalOrderLedger.accountKey(email))),
                LocalMenuRepository(context, email, owner, LocalMenuAssetStore(context, email)))
        }
    }
    internal fun ownerOrdersViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            if (NetworkModule.useRemoteApi) return@initializer OwnerOrdersViewModel(createSavedStateHandle(), com.foodrescue.app.feature.store.data.remote.RemoteOwnerOrderRepository(ownerApi, ownerContext, remoteOrders))
            val storeId = LocalPublicStoreRepository(context).register(LocalOrderLedger.accountKey(email))
            OwnerOrdersViewModel(createSavedStateHandle(), LocalOwnerOrderRepository(LocalOrderLedger(context),
                storeId, LocalOwnerStoreRepository(context, email)))
        }
    }

    internal fun employeesViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            if (NetworkModule.useRemoteApi) return@initializer EmployeeViewModel(createSavedStateHandle(), com.foodrescue.app.feature.store.data.remote.RemoteEmployeeRepository(ownerApi, ownerContext))
            val storeId = LocalPublicStoreRepository(context).register(LocalOrderLedger.accountKey(email))
            EmployeeViewModel(createSavedStateHandle(), LocalEmployeeRepository(email, storeId,
                LocalOwnerStoreRepository(context, email), LocalEmployeeDirectory(context)))
        }
    }
    internal fun revenueViewModelFactory(email: String) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            if (NetworkModule.useRemoteApi) return@initializer RevenueViewModel(createSavedStateHandle(), com.foodrescue.app.feature.store.data.remote.RemoteRevenueRepository(ownerApi, ownerContext))
            val storeId = LocalPublicStoreRepository(context).register(LocalOrderLedger.accountKey(email))
            RevenueViewModel(createSavedStateHandle(), LocalRevenueRepository(storeId,
                LocalOwnerStoreRepository(context, email), LocalOrderLedger(context), LocalSettlementStore(context),
                LocalComplaintHolds(context), OWNER_COMMISSION_BPS,
                policy = com.foodrescue.app.feature.finance.data.LocalFinancialPolicyStore(context)))
        }
    }
    internal fun storeApplicationsViewModelFactory(email: String) = viewModelFactory {
        initializer {
            if (NetworkModule.useRemoteApi) return@initializer StoreApplicationsViewModel(createSavedStateHandle(), com.foodrescue.app.feature.account.data.remote.RemoteStoreApplicationRepository(adminApi))
           
            StoreApplicationsViewModel(createSavedStateHandle(),
                LocalStoreApplicationRepository(checkNotNull(this[APPLICATION_KEY]), email))
        }
    }
    internal fun staffAccessRepository(context: Context): StaffAccessRepository = LocalEmployeeDirectory(context)
    internal fun staffAccessViewModelFactory(email: String) = viewModelFactory {
        initializer { StaffAccessViewModel(email, staffAccessRepository(checkNotNull(this[APPLICATION_KEY]))) }
    }
    internal fun staffPackingViewModelFactory(email: String, ownerOperations: Boolean = false) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            StaffPackingViewModel(createSavedStateHandle(), if (NetworkModule.useRemoteApi) com.foodrescue.app.feature.staff.data.remote.RemoteStaffPackingRepository(storeOps, if (ownerOperations) ownerOperationsContext else staffContext) else LocalStaffPackingRepository(context, email, LocalEmployeeDirectory(context)))
        }
    }
    internal fun staffHandoverViewModelFactory(email: String, ownerOperations: Boolean = false) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            StaffHandoverViewModel(createSavedStateHandle(), if (NetworkModule.useRemoteApi) com.foodrescue.app.feature.staff.data.remote.RemoteStaffHandoverRepository(storeOps, if (ownerOperations) ownerOperationsContext else staffContext) else LocalStaffHandoverRepository(context, email, LocalEmployeeDirectory(context)))
        }
    }
    internal fun staffBoxConditionViewModelFactory(email: String, ownerOperations: Boolean = false) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            StaffBoxConditionViewModel(createSavedStateHandle(), if (NetworkModule.useRemoteApi) com.foodrescue.app.feature.staff.data.remote.RemoteStaffBoxConditionRepository(storeOps, if (ownerOperations) ownerOperationsContext else staffContext) else LocalStaffBoxConditionRepository(context, email, LocalEmployeeDirectory(context)))
        }
    }
    internal fun staffNoShowViewModelFactory(email: String, ownerOperations: Boolean = false) = viewModelFactory {
        initializer {
            val context = checkNotNull(this[APPLICATION_KEY])
            StaffNoShowViewModel(createSavedStateHandle(), if (NetworkModule.useRemoteApi) com.foodrescue.app.feature.staff.data.remote.RemoteStaffNoShowRepository(storeOps, if (ownerOperations) ownerOperationsContext else staffContext) else LocalStaffNoShowRepository(context, email, LocalEmployeeDirectory(context)))
        }
    }

}
