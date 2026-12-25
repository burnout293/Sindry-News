package io.github.burnout293.news.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressable(label: String, onClick: () -> Unit, onLongClick: (() -> Unit)?): Modifier =
    combinedClickable(onClickLabel = label, role = Role.Button, onLongClick = onLongClick, onClick = onClick)
