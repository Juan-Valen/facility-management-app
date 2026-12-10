package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Text decided by a ViewModel and shown by the UI (part 12): either a string resource with arguments, resolved
 * in the user's language when shown, or raw text that is already final (e.g. the server's own error message).
 * Arguments may themselves be [UiText]. ViewModels stay free of Compose and tests can compare values.
 */
@Immutable
sealed interface UiText {
    data class Raw(val text: String) : UiText
    data class Res(val res: StringResource, val args: List<Any> = emptyList()) : UiText {
        /** The resource key, e.g. "order_x_placed_x_items" (for tests and logs). */
        val key: String get() = res.key
    }
}

fun text(res: StringResource, vararg args: Any): UiText = UiText.Res(res, args.toList())

/** Error message for a failure: the server's own words if it gave some, otherwise "try again". */
fun reason(e: Throwable?): UiText = e?.message?.takeIf { it.isNotBlank() }?.let { UiText.Raw(it) } ?: text(Res.string.try_again)

/** The error's own message, or [fallback] when there is none. */
fun Throwable?.messageOr(fallback: UiText): UiText = this?.message?.takeIf { it.isNotBlank() }?.let { UiText.Raw(it) } ?: fallback

@Composable
fun UiText.asString(): String = when (this) {
    is UiText.Raw -> text
    is UiText.Res -> stringResource(res, *args.map { if (it is UiText) it.asString() else it }.toTypedArray())
}

suspend fun UiText.resolve(): String = when (this) {
    is UiText.Raw -> text
    is UiText.Res -> getString(res, *args.map { if (it is UiText) it.resolve() else it }.toTypedArray())
}
