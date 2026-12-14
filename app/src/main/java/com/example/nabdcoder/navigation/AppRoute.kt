package com.example.nabdcoder.navigation

import androidx.annotation.StringRes
import com.example.nabdcoder.R

enum class AppRoute(
    val path: String,
    @StringRes val titleResId: Int,
    @StringRes val emptyStateResId: Int,
    @StringRes val navigationLabelResId: Int,
) {
    Setup(
        path = "setup",
        titleResId = R.string.setup_title,
        emptyStateResId = R.string.setup_empty_state,
        navigationLabelResId = R.string.setup_navigation,
    ),
    Repositories(
        path = "repositories",
        titleResId = R.string.repositories_title,
        emptyStateResId = R.string.repositories_empty_state,
        navigationLabelResId = R.string.repositories_navigation,
    ),
    Sessions(
        path = "sessions",
        titleResId = R.string.sessions_title,
        emptyStateResId = R.string.sessions_empty_state,
        navigationLabelResId = R.string.sessions_navigation,
    ),
    Session(
        path = "session",
        titleResId = R.string.session_title,
        emptyStateResId = R.string.session_empty_state,
        navigationLabelResId = R.string.session_navigation,
    ),
    Review(
        path = "review",
        titleResId = R.string.review_title,
        emptyStateResId = R.string.review_empty_state,
        navigationLabelResId = R.string.review_navigation,
    ),
    Settings(
        path = "settings",
        titleResId = R.string.settings_title,
        emptyStateResId = R.string.settings_empty_state,
        navigationLabelResId = R.string.settings_navigation,
    );

    companion object {
        val startDestination: String = Session.path
    }
}
