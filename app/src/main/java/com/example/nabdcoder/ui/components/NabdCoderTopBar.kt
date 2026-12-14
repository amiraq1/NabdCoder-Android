package com.example.nabdcoder.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.nabdcoder.R
import com.example.nabdcoder.navigation.AppRoute

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NabdCoderTopBar(
    title: String,
    currentDestination: AppRoute,
    onNavigate: (String) -> Unit,
) {
    var menuExpanded by remember(currentDestination) { mutableStateOf(false) }
    val menuDescription = stringResource(R.string.navigation_menu_content_description)
    val iconColor = MaterialTheme.colorScheme.onSurface

    CenterAlignedTopAppBar(
        title = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
        },
        navigationIcon = {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        contentDescription = menuDescription
                    },
                ) {
                    Canvas(modifier = Modifier.size(24.dp)) {
                        val stroke = 2.dp.toPx()
                        val left = size.width * 0.2f
                        val right = size.width * 0.8f
                        listOf(0.28f, 0.5f, 0.72f).forEach { fraction ->
                            val y = size.height * fraction
                            drawLine(
                                color = iconColor,
                                start = androidx.compose.ui.geometry.Offset(left, y),
                                end = androidx.compose.ui.geometry.Offset(right, y),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    AppRoute.entries.forEach { route ->
                        DropdownMenuItem(
                            text = { Text(stringResource(route.navigationLabelResId)) },
                            enabled = route != currentDestination,
                            onClick = {
                                menuExpanded = false
                                onNavigate(route.path)
                            },
                        )
                    }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
    )
}
