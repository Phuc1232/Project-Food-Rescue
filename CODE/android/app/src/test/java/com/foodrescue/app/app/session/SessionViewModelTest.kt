package com.foodrescue.app.app.session

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.app.navigation.Destinations
import com.foodrescue.app.app.navigation.RoleNavigation
import org.junit.Assert.*
import org.junit.Test

class SessionViewModelTest {
    @Test fun loginAndProfileChangesSurviveOwnerRecreation() {
        val saved = SavedStateHandle()
        val session = SessionViewModel(saved)
        assertEquals(Destinations.AUTH, RoleNavigation.destinationFor(session.role))
        session.signInCustomer(" Bao ", " bao@example.com ")
        assertTrue(session.updateProfile(" Bao Nguyen ", "0901234567"))
        val restored = SessionViewModel(saved)
        assertEquals("Bao Nguyen", restored.profile?.name)
        assertEquals("bao@example.com", restored.profile?.email)
        assertEquals("0901234567", restored.profile?.phone)
        assertEquals(Destinations.CUSTOMER, RoleNavigation.destinationFor(restored.role))
    }

    @Test fun invalidProfileDoesNotReplaceSavedValues() {
        val session = SessionViewModel(SavedStateHandle())
        assertFalse(session.updateProfile("Bao", ""))
        session.signInCustomer("Bao", "bao@example.com")
        assertFalse(session.updateProfile(" ", "0901234567"))
        assertFalse(session.updateProfile("Bao", "123"))
        assertEquals("Bao", session.profile?.name)
        assertEquals("", session.profile?.phone)
    }

    @Test fun logoutClearsAccountAndSavedSession() {
        val saved = SavedStateHandle()
        val session = SessionViewModel(saved)
        session.signInCustomer("Bao", "bao@example.com")
        session.signOut()
        assertNull(session.profile)
        assertNull(SessionViewModel(saved).profile)
        assertTrue(saved.keys().isEmpty())
    }
}
