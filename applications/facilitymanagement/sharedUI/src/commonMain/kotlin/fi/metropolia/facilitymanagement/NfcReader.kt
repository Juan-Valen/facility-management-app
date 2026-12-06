package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable

@Composable
internal expect fun NfcReader(onResult: (String?, String?) -> Unit)
