package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable

/**
 * System back (Android back button/gesture) closes the current in-app screen instead of the app.
 * iOS has no system back button; screens use their own back arrow there, so it's a no-op.
 */
@Composable
internal expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
