package app.vdvoem.feature.calendar

/** Редактор отличает ещё не загруженную запись от удалённой и от нового события. */
internal sealed interface CalendarEditor {
    data object Closed : CalendarEditor
    data object Loading : CalendarEditor
    data object Missing : CalendarEditor
    data class Ready(val editingId: String?, val event: EventUi?) : CalendarEditor
}

internal fun calendarEditor(
    open: Boolean,
    editingId: String?,
    state: CalendarUiState
): CalendarEditor {
    if (!open) return CalendarEditor.Closed
    if (editingId == null) return CalendarEditor.Ready(editingId = null, event = null)
    if (state.loading) return CalendarEditor.Loading
    val event = state.editableEvents.firstOrNull { it.id == editingId }
        ?: return CalendarEditor.Missing
    return CalendarEditor.Ready(editingId, event)
}
