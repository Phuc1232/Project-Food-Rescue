// AC-13,17,24: AuthMailSender responsibility.
package com.foodrescue.backend.auth.mail

import com.foodrescue.backend.auth.TokenPurpose
/** [code] is the 6-digit one-time code (FE-BE integration) the user types into the Android app. */
interface AuthMailSender { fun send(email: String,purpose: TokenPurpose,code: String) }
