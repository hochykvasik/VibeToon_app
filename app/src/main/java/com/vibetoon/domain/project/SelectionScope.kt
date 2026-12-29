package com.vibetoon.domain.project

/** Область выбора редактора. Смена кадра всегда сбрасывает CE L_SELECTION. */
enum class SelectionScope { PROJECT, CEL }

data class ScopedSelection(val scope: SelectionScope = SelectionScope.PROJECT, val ids: Set<Int> = emptySet()) {
    fun project(): ScopedSelection = if (scope == SelectionScope.PROJECT) this else ScopedSelection(SelectionScope.PROJECT)
    fun cel(): ScopedSelection = if (scope == SelectionScope.CEL) this else ScopedSelection(SelectionScope.CEL)
}
