package com.foodrescue.app.core.network

import java.io.File

/** Authenticated file transport installed by the application composition root. */
object ProtectedFileContent {
    var copyTo: (String, File) -> Unit = { _, _ -> error("File transport is not initialized") }
}
